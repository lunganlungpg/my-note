package com.example.ui.aistudio

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.example.ai.StudioImageEngine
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
import kotlinx.coroutines.launch

@Composable
fun ImageStudioTab(
    uiState: AiStudioUiState,
    onSelectEngine: (StudioImageEngine) -> Unit,
    onPickPhotoUri: (Uri) -> Unit,
    onUseCurrentNotePage: () -> Unit,
    onClearSourceImage: () -> Unit,
    onGenerateOrEdit: (String) -> Unit,
    onSelectHistoryItem: (String) -> Unit,
    onEditSelectedResult: () -> Unit,
    onSavePngToUri: (Uri) -> Unit,
    onCreateShareUri: suspend () -> Result<Uri>,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var promptDraft by remember { mutableStateOf("") }

    // Zero-permission Android Photo Picker (Google Play Policy compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) onPickPhotoUri(uri)
    }

    val savePngLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png"),
    ) { uri ->
        if (uri != null) onSavePngToUri(uri)
    }

    val isEditMode = uiState.imageSourceBitmap != null
    val quickPrompts = if (isEditMode) {
        listOf(
            "Turn this handwritten sketch into a clean textbook diagram with crisp labels",
            "Redraw as a minimalist pastel vector schematic with clear callouts",
            "Annotate key equations and angles cleanly on grid paper",
        )
    } else {
        listOf(
            "Clean geometric textbook diagram of the unit circle with sin, cos, and special angles",
            "Isometric diagram of solar system orbital mechanics study poster",
            "Calculus Riemann sum vs exact integral area under curve diagram",
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Engine Picker + Mode Switcher Card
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isEditMode) "Edit & Redraw Mode" else "Create Image & Diagram Mode",
                            style = MaterialTheme.typography.titleSmall,
                            color = SlateInk,
                        )
                        Text(
                            text = uiState.selectedImageEngine.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateInkMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            modifier = Modifier.testTag("image_studio_pick_photo_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PhotoLibrary,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Photo", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = onUseCurrentNotePage,
                            modifier = Modifier.testTag("image_studio_use_note_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Description,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Note", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                // Image Engine Picker Chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StudioImageEngine.entries.forEach { engine ->
                        val selected = uiState.selectedImageEngine == engine
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectEngine(engine) },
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
                            modifier = Modifier.testTag("image_engine_${engine.name.lowercase()}"),
                        )
                    }
                }

                // Active Input Image Preview when Editing
                if (uiState.imageSourceBitmap != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = CobaltContainer.copy(alpha = 0.6f),
                        border = BorderStroke(1.dp, CobaltPrimary.copy(alpha = 0.3f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Image(
                                bitmap = uiState.imageSourceBitmap.asImageBitmap(),
                                contentDescription = "Source image to edit",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = uiState.imageSourceLabel ?: "Source Image",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = CobaltOnContainer,
                                )
                                Text(
                                    text = "Describe how to redraw, annotate, or transform this image",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CobaltOnContainer.copy(alpha = 0.8f),
                                )
                            }
                            IconButton(
                                onClick = onClearSourceImage,
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Clear source image",
                                    tint = CobaltOnContainer,
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = promptDraft,
                    onValueChange = { promptDraft = it },
                    label = {
                        Text(if (isEditMode) "Edit or redesign instructions" else "Describe the image or diagram to create")
                    },
                    placeholder = {
                        Text(
                            if (isEditMode) "e.g. Clean up into a crisp pastel diagram…"
                            else "e.g. Clean geometry diagram of a unit circle…",
                        )
                    },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("image_studio_prompt_input"),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    quickPrompts.forEach { sample ->
                        AssistChip(
                            onClick = { promptDraft = sample },
                            label = {
                                Text(
                                    text = sample,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }

                Button(
                    onClick = { onGenerateOrEdit(promptDraft) },
                    enabled = !uiState.isGeneratingImage && promptDraft.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("image_studio_generate_button"),
                ) {
                    if (uiState.isGeneratingImage) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isEditMode) "Creating edited artwork…" else "Generating artwork…")
                    } else {
                        Icon(
                            imageVector = Icons.Filled.AutoFixHigh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isEditMode) {
                                "Edit via ${uiState.selectedImageEngine.shortTitle}"
                            } else {
                                "Generate via ${uiState.selectedImageEngine.shortTitle}"
                            },
                        )
                    }
                }
            }
        }

        if (!uiState.imageError.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = TargetRed.copy(alpha = 0.09f),
                border = BorderStroke(1.dp, TargetRed.copy(alpha = 0.3f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = uiState.imageError,
                    style = MaterialTheme.typography.bodySmall,
                    color = TargetRed,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        // Selected Generated / Edited Image Preview Card
        val selected = uiState.selectedGeneratedImage
        if (selected != null) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = StudioSurface,
                border = BorderStroke(1.dp, StudioBorder),
                shadowElevation = 3.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("image_studio_result_card"),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!selected.failoverNote.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = EmeraldContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = selected.failoverNote,
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldSuccess,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(
                                (selected.bitmap.width.toFloat() / selected.bitmap.height.coerceAtLeast(1).toFloat())
                                    .coerceIn(0.65f, 1.8f),
                            )
                            .clip(RoundedCornerShape(16.dp))
                            .background(StudioSurfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = selected.bitmap.asImageBitmap(),
                            contentDescription = selected.prompt,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (selected.isEdit) "Edited Result" else "Generated Artwork",
                            style = MaterialTheme.typography.labelLarge,
                            color = SlateInk,
                        )
                        Text(
                            text = "${selected.engineUsed} · ${selected.latencyMs}ms",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = EmeraldSuccess,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (selected.caption.isNotBlank()) {
                        Text(
                            text = selected.caption,
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateInkMuted,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onEditSelectedResult,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("image_studio_iterate_edit_button"),
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Edit", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    onCreateShareUri().onSuccess { uri ->
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "image/png"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        runCatching {
                                            context.startActivity(Intent.createChooser(intent, "Share AI Image"))
                                        }.onFailure {
                                            onShowMessage("No app available to share image")
                                        }
                                    }.onFailure { err ->
                                        onShowMessage(err.localizedMessage ?: "Share failed")
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("image_studio_share_button"),
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Share", maxLines = 1)
                        }
                        Button(
                            onClick = { savePngLauncher.launch("LiveMaths_AI_${selected.id.take(6)}.png") },
                            colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("image_studio_save_button"),
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Save", maxLines = 1)
                        }
                    }
                }
            }
        }

        // Session Gallery Strip
        if (uiState.generatedImages.size > 1) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Recent Creations (${uiState.generatedImages.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = SlateInkMuted,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    uiState.generatedImages.forEach { item ->
                        val isCurrent = item.id == selected?.id
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                width = if (isCurrent) 2.dp else 1.dp,
                                color = if (isCurrent) CobaltPrimary else StudioBorder,
                            ),
                            modifier = Modifier
                                .size(72.dp)
                                .clickable { onSelectHistoryItem(item.id) },
                        ) {
                            Image(
                                bitmap = item.bitmap.asImageBitmap(),
                                contentDescription = item.prompt,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }
}
