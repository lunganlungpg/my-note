package com.example.ui.aistudio

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.ResearchCitation
import com.example.ai.StudioResearchEngine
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
import com.example.ui.viewmodel.ResearchRunStatus

@Composable
fun DeepResearchTab(
    uiState: AiStudioUiState,
    onSelectEngine: (StudioResearchEngine) -> Unit,
    onStartResearch: (String) -> Unit,
    onCancelResearch: () -> Unit,
    onCopyReport: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    var queryDraft by remember(uiState.researchQuery) {
        mutableStateOf(uiState.researchQuery)
    }

    val isRunning = uiState.researchStatus == ResearchRunStatus.STARTING ||
        uiState.researchStatus == ResearchRunStatus.IN_PROGRESS

    val sampleTopics = listOf(
        "Compare numerical stability of LU decomposition, QR, and SVD for ill-conditioned matrices",
        "Survey recent breakthroughs in sparse transformer architectures and attention efficiency",
        "Summarize applications of Fourier transforms in medical MRI imaging with references",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Research Composer Card
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = StudioSurface,
            border = BorderStroke(1.dp, StudioBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Deep Research Studio",
                        style = MaterialTheme.typography.titleSmall,
                        color = SlateInk,
                    )
                    Text(
                        text = uiState.selectedResearchEngine.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateInkMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Research Engine Selector Chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StudioResearchEngine.entries.forEach { engine ->
                        val selected = uiState.selectedResearchEngine == engine
                        FilterChip(
                            selected = selected,
                            onClick = { if (!isRunning) onSelectEngine(engine) },
                            label = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = engine.shortTitle,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                    if (engine.isFreeFriendly) {
                                        Text(
                                            text = "FREE",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) Color.White.copy(alpha = 0.9f) else EmeraldSuccess,
                                        )
                                    }
                                }
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = if (engine.isFreeFriendly) CobaltPrimary else SlateInk,
                                selectedLabelColor = Color.White,
                            ),
                            modifier = Modifier.testTag("research_engine_${engine.name.lowercase()}"),
                        )
                    }
                }

                OutlinedTextField(
                    value = queryDraft,
                    onValueChange = { queryDraft = it },
                    enabled = !isRunning,
                    label = { Text("Research question or topic") },
                    placeholder = { Text("Ask for an in-depth cited literature or web report…") },
                    minLines = 2,
                    maxLines = 5,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("deep_research_input"),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    sampleTopics.forEach { topic ->
                        AssistChip(
                            onClick = { if (!isRunning) queryDraft = topic },
                            label = {
                                Text(
                                    text = topic,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }

                if (isRunning) {
                    OutlinedButton(
                        onClick = onCancelResearch,
                        border = BorderStroke(1.dp, TargetRed.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("deep_research_stop_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.StopCircle,
                            contentDescription = null,
                            tint = TargetRed,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Stop Research (${formatElapsed(uiState.researchElapsedSeconds)})", color = TargetRed)
                    }
                } else {
                    Button(
                        onClick = { onStartResearch(queryDraft) },
                        enabled = queryDraft.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("deep_research_start_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.TravelExplore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Run Deep Research (${uiState.selectedResearchEngine.shortTitle})")
                    }
                }
            }
        }

        // Live Progress Card
        if (isRunning || (uiState.researchProgressNotes.isNotEmpty() && uiState.researchStatus != ResearchRunStatus.IDLE)) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (uiState.researchStatus == ResearchRunStatus.COMPLETED) {
                    EmeraldSuccess.copy(alpha = 0.08f)
                } else {
                    CobaltContainer.copy(alpha = 0.55f)
                },
                border = BorderStroke(
                    1.dp,
                    if (uiState.researchStatus == ResearchRunStatus.COMPLETED) {
                        EmeraldSuccess.copy(alpha = 0.35f)
                    } else {
                        CobaltPrimary.copy(alpha = 0.30f)
                    },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("deep_research_progress_card"),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (isRunning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = CobaltPrimary,
                                )
                            } else if (uiState.researchStatus == ResearchRunStatus.COMPLETED) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = EmeraldSuccess,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Text(
                                text = when (uiState.researchStatus) {
                                    ResearchRunStatus.STARTING -> "Starting Deep Research…"
                                    ResearchRunStatus.IN_PROGRESS -> "Researching & verifying sources…"
                                    ResearchRunStatus.COMPLETED -> "Deep Research complete"
                                    ResearchRunStatus.CANCELLED -> "Research cancelled"
                                    ResearchRunStatus.FAILED -> "Research failed"
                                    ResearchRunStatus.IDLE -> ""
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = SlateInk,
                            )
                        }

                        Text(
                            text = formatElapsed(uiState.researchElapsedSeconds),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = SlateInkMuted,
                        )
                    }

                    if (isRunning) {
                        LinearProgressIndicator(
                            color = CobaltPrimary,
                            trackColor = Color.White.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    uiState.researchProgressNotes.forEach { note ->
                        Text(
                            text = "• $note",
                            style = MaterialTheme.typography.bodySmall,
                            color = CobaltOnContainer,
                        )
                    }
                }
            }
        }

        // Error Card with quick Settings shortcut
        if (!uiState.researchError.isNullOrBlank()) {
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
                        text = uiState.researchError,
                        style = MaterialTheme.typography.bodySmall,
                        color = TargetRed,
                    )
                    TextButton(onClick = onOpenSettings) {
                        Text("Open Multi-AI Key Settings", color = CobaltPrimary)
                    }
                }
            }
        }

        // Final Research Report
        if (uiState.researchReport.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = StudioSurface,
                border = BorderStroke(1.dp, StudioBorder),
                shadowElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("deep_research_report_card"),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Research Findings",
                                style = MaterialTheme.typography.titleMedium,
                                color = SlateInk,
                            )
                            if (uiState.researchEngineUsed.isNotBlank()) {
                                Text(
                                    text = uiState.researchEngineUsed,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = EmeraldSuccess,
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("Deep Research Report", uiState.researchReport))
                                onCopyReport()
                            },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = "Copy report",
                                tint = SlateInkMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    HorizontalDivider(color = StudioBorder)
                    Text(
                        text = uiState.researchReport,
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateInk,
                    )
                }
            }
        }

        // Cited Findings & Source Links
        if (uiState.researchCitations.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = StudioSurface,
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("deep_research_citations_card"),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Public,
                            contentDescription = null,
                            tint = CobaltPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Cited Sources (${uiState.researchCitations.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = SlateInk,
                        )
                    }
                    uiState.researchCitations.forEachIndexed { idx, citation ->
                        CitationRow(
                            index = idx + 1,
                            citation = citation,
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(citation.url)))
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CitationRow(
    index: Int,
    citation: ResearchCitation,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = StudioSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "[$index]",
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono),
                color = CobaltPrimary,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = citation.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = SlateInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = citation.url,
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateInkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = "Open source link",
                tint = CobaltPrimary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

private fun formatElapsed(seconds: Int): String {
    val mins = seconds / 60
    val secs = seconds % 60
    return if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
}
