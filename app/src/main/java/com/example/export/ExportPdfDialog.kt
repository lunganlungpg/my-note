package com.example.export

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltOnContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.SlateInk
import com.example.ui.theme.SlateInkMuted
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceVariant

@Composable
fun ExportPdfDialog(
    noteTitle: String,
    totalPages: Int,
    currentPageIndex: Int,
    allowCurrentPageChoice: Boolean,
    isExporting: Boolean,
    onDismiss: () -> Unit,
    onSaveAsPdf: (PdfExportOptions) -> Unit,
    onSharePdf: (PdfExportOptions) -> Unit,
    viewportWidthPx: Float = 0f,
    viewportHeightPx: Float = 0f,
    viewportDensity: Float = 2f,
) {
    // Default to Current Page when launched from an open canvas page
    var currentPageOnly by remember(allowCurrentPageChoice, currentPageIndex) {
        mutableStateOf(allowCurrentPageChoice)
    }
    var includePaper by remember { mutableStateOf(true) }
    var includePreviews by remember { mutableStateOf(true) }

    val effectiveCurrentPageOnly = allowCurrentPageChoice && (totalPages <= 1 || currentPageOnly)
    val suggestedFileName = remember(noteTitle, effectiveCurrentPageOnly, currentPageIndex, totalPages) {
        NotePdfExporter.buildSuggestedFileName(
            title = noteTitle,
            currentPageOnly = effectiveCurrentPageOnly,
            currentPageIndex = currentPageIndex,
            totalPages = totalPages,
        )
    }

    val currentOptions = PdfExportOptions(
        currentPageOnly = effectiveCurrentPageOnly,
        currentPageIndex = currentPageIndex,
        includePaperPattern = includePaper,
        includePendingPreviews = includePreviews,
        viewportWidthPx = viewportWidthPx,
        viewportHeightPx = viewportHeightPx,
        viewportDensity = viewportDensity,
    )

    Dialog(
        onDismissRequest = { if (!isExporting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = StudioSurface,
            border = BorderStroke(1.dp, StudioBorder),
            shadowElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .testTag("export_pdf_dialog"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CobaltContainer,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PictureAsPdf,
                                contentDescription = null,
                                tint = CobaltPrimary,
                                modifier = Modifier.padding(8.dp),
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.title_export_pdf),
                                style = MaterialTheme.typography.titleLarge,
                                color = SlateInk,
                            )
                            Text(
                                text = suggestedFileName,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = SlateInkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        enabled = !isExporting,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.cd_close_dialog),
                            tint = SlateInkMuted,
                        )
                    }
                }

                HorizontalDivider(color = StudioBorder)

                // Page Scope Selector (Current Page first when open on canvas)
                if (allowCurrentPageChoice && totalPages > 1) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.pdf_scope_section),
                            style = MaterialTheme.typography.titleSmall,
                            color = SlateInk,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = currentPageOnly,
                                onClick = { currentPageOnly = true },
                                label = { Text("${stringResource(R.string.pdf_scope_current)} (${currentPageIndex + 1})") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CobaltContainer,
                                    selectedLabelColor = CobaltOnContainer,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pdf_scope_current_chip"),
                            )
                            FilterChip(
                                selected = !currentPageOnly,
                                onClick = { currentPageOnly = false },
                                label = { Text("${stringResource(R.string.pdf_scope_all)} ($totalPages)") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CobaltContainer,
                                    selectedLabelColor = CobaltOnContainer,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pdf_scope_all_chip"),
                            )
                        }
                    }
                } else if (allowCurrentPageChoice) {
                    Text(
                        text = "Exports Page ${currentPageIndex + 1} preserving handwritten ink, calligraphy, and rendered matrices in exact layout.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateInkMuted,
                    )
                }

                // Paper pattern toggle
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = StudioSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.pdf_include_paper),
                                style = MaterialTheme.typography.bodyMedium,
                                color = SlateInk,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = includePaper,
                                onCheckedChange = { includePaper = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = CobaltPrimary,
                                ),
                                modifier = Modifier.testTag("pdf_include_paper_switch"),
                            )
                        }

                        HorizontalDivider(color = StudioBorder)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.pdf_include_previews),
                                style = MaterialTheme.typography.bodyMedium,
                                color = SlateInk,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = includePreviews,
                                onCheckedChange = { includePreviews = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = CobaltPrimary,
                                ),
                                modifier = Modifier.testTag("pdf_include_previews_switch"),
                            )
                        }
                    }
                }

                if (isExporting) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = CobaltPrimary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.pdf_exporting),
                            style = MaterialTheme.typography.bodyMedium,
                            color = SlateInkMuted,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                // Action Buttons: Share PDF + Save as PDF
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { onSharePdf(currentOptions) },
                        enabled = !isExporting,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("share_pdf_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_share_pdf))
                    }

                    Button(
                        onClick = { onSaveAsPdf(currentOptions) },
                        enabled = !isExporting,
                        colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("save_pdf_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_save_pdf))
                    }
                }
            }
        }
    }
}
