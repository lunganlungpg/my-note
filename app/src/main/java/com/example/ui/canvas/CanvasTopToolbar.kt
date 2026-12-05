package com.example.ui.canvas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.outlined.AutoFixOff
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.NoteRepository
import com.example.model.DrawingTool
import com.example.model.PaperStyle
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.HighlighterColorSwatches
import com.example.ui.theme.PenColorSwatches
import com.example.ui.theme.SlateInk
import com.example.ui.theme.SlateInkMuted
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSurface

@Composable
fun CanvasTopToolbar(
    title: String,
    createdAt: Long,
    paperStyle: PaperStyle,
    activeTool: DrawingTool,
    penColorArgb: Int,
    penWidthPx: Float,
    highlighterColorArgb: Int,
    highlighterWidthPx: Float,
    canUndo: Boolean,
    canRedo: Boolean,
    onBackClick: () -> Unit,
    onTitleClick: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSelectTool: (DrawingTool) -> Unit,
    onSelectPenColor: (Int) -> Unit,
    onPenWidthChange: (Float) -> Unit,
    onSelectHighlighterColor: (Int) -> Unit,
    onHighlighterWidthChange: (Float) -> Unit,
    onClearPageClick: () -> Unit,
    onSelectPaperStyle: (PaperStyle) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPenPopover by remember { mutableStateOf(false) }
    var showHighlighterPopover by remember { mutableStateOf(false) }
    var showPaperMenu by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Floating Pill Toolbar
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = StudioSurface.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, StudioBorder),
            shadowElevation = 6.dp,
            tonalElevation = 1.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 920.dp)
                .testTag("canvas_top_toolbar"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Left: Back + Editable Title & Date
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("back_to_library_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back_to_library),
                        tint = SlateInk,
                    )
                }

                Column(
                    modifier = Modifier
                        .widthIn(min = 84.dp, max = 160.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onTitleClick)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("note_title_button"),
                ) {
                    Text(
                        text = title.ifBlank { NoteRepository.formatDefaultNoteTitle(createdAt) },
                        style = MaterialTheme.typography.titleSmall,
                        color = SlateInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = NoteRepository.formatShortDate(createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateInkMuted,
                        maxLines = 1,
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                // Center: Scrollable Studio Ink Tools
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onUndo,
                        enabled = canUndo,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("undo_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = stringResource(R.string.cd_undo),
                            tint = if (canUndo) SlateInk else SlateInkMuted.copy(alpha = 0.35f),
                        )
                    }

                    IconButton(
                        onClick = onRedo,
                        enabled = canRedo,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("redo_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Redo,
                            contentDescription = stringResource(R.string.cd_redo),
                            tint = if (canRedo) SlateInk else SlateInkMuted.copy(alpha = 0.35f),
                        )
                    }

                    ToolIconButton(
                        icon = Icons.Filled.Create,
                        contentDescription = stringResource(R.string.cd_tool_pen),
                        selected = activeTool == DrawingTool.PEN,
                        swatchColor = Color(penColorArgb),
                        testTag = "tool_pen_button",
                        onClick = {
                            if (activeTool == DrawingTool.PEN) {
                                showPenPopover = !showPenPopover
                            } else {
                                onSelectTool(DrawingTool.PEN)
                                showPenPopover = false
                            }
                            showHighlighterPopover = false
                        },
                    )

                    ToolIconButton(
                        icon = Icons.Filled.BorderColor,
                        contentDescription = stringResource(R.string.cd_tool_highlighter),
                        selected = activeTool == DrawingTool.HIGHLIGHTER,
                        swatchColor = Color(highlighterColorArgb).copy(alpha = 1f),
                        testTag = "tool_highlighter_button",
                        onClick = {
                            if (activeTool == DrawingTool.HIGHLIGHTER) {
                                showHighlighterPopover = !showHighlighterPopover
                            } else {
                                onSelectTool(DrawingTool.HIGHLIGHTER)
                                showHighlighterPopover = false
                            }
                            showPenPopover = false
                        },
                    )

                    ToolIconButton(
                        icon = Icons.Outlined.AutoFixOff,
                        contentDescription = stringResource(R.string.cd_tool_eraser),
                        selected = activeTool == DrawingTool.ERASER,
                        swatchColor = null,
                        testTag = "tool_eraser_button",
                        onClick = {
                            showPenPopover = false
                            showHighlighterPopover = false
                            onSelectTool(DrawingTool.ERASER)
                        },
                    )

                    ToolIconButton(
                        icon = Icons.Outlined.Gesture,
                        contentDescription = stringResource(R.string.cd_tool_lasso),
                        selected = activeTool == DrawingTool.LASSO,
                        swatchColor = null,
                        testTag = "tool_lasso_button",
                        onClick = {
                            showPenPopover = false
                            showHighlighterPopover = false
                            onSelectTool(DrawingTool.LASSO)
                        },
                    )

                    IconButton(
                        onClick = {
                            showPenPopover = false
                            showHighlighterPopover = false
                            onClearPageClick()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("clear_page_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteSweep,
                            contentDescription = stringResource(R.string.cd_clear_page),
                            tint = SlateInk,
                        )
                    }

                    Box {
                        IconButton(
                            onClick = {
                                showPenPopover = false
                                showHighlighterPopover = false
                                showPaperMenu = true
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("paper_style_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.GridOn,
                                contentDescription = stringResource(R.string.cd_paper_style),
                                tint = SlateInk,
                            )
                        }
                        DropdownMenu(
                            expanded = showPaperMenu,
                            onDismissRequest = { showPaperMenu = false },
                        ) {
                            PaperStyle.entries.forEach { style ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (style == paperStyle) "✓ ${style.label}" else style.label,
                                            color = if (style == paperStyle) CobaltPrimary else SlateInk,
                                        )
                                    },
                                    onClick = {
                                        showPaperMenu = false
                                        onSelectPaperStyle(style)
                                    },
                                )
                            }
                        }
                    }
                }

                // Right: Settings Gear
                IconButton(
                    onClick = {
                        showPenPopover = false
                        showHighlighterPopover = false
                        onOpenSettings()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = stringResource(R.string.cd_settings),
                        tint = SlateInk,
                    )
                }
            }
        }

        // Floating Pen Palette & Stroke Thickness Popover
        AnimatedVisibility(
            visible = showPenPopover,
            enter = fadeIn(spring()) + expandVertically(spring()),
            exit = fadeOut() + shrinkVertically(),
        ) {
            InkOptionsPopover(
                title = "Pen Ink",
                swatches = PenColorSwatches,
                selectedArgb = penColorArgb,
                strokeWidth = penWidthPx,
                widthRange = 2f..20f,
                onSelectColor = onSelectPenColor,
                onWidthChange = onPenWidthChange,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        // Floating Highlighter Palette & Width Popover
        AnimatedVisibility(
            visible = showHighlighterPopover,
            enter = fadeIn(spring()) + expandVertically(spring()),
            exit = fadeOut() + shrinkVertically(),
        ) {
            InkOptionsPopover(
                title = "Highlighter",
                swatches = HighlighterColorSwatches,
                selectedArgb = highlighterColorArgb,
                strokeWidth = highlighterWidthPx,
                widthRange = 14f..44f,
                onSelectColor = onSelectHighlighterColor,
                onWidthChange = onHighlighterWidthChange,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun ToolIconButton(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    swatchColor: Color?,
    testTag: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(if (selected) CobaltContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (selected) CobaltPrimary else SlateInk,
            modifier = Modifier.size(22.dp),
        )
        if (swatchColor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 7.dp)
                    .size(width = 16.dp, height = 3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(swatchColor),
            )
        }
    }
}

@Composable
private fun InkOptionsPopover(
    title: String,
    swatches: List<Color>,
    selectedArgb: Int,
    strokeWidth: Float,
    widthRange: ClosedFloatingPointRange<Float>,
    onSelectColor: (Int) -> Unit,
    onWidthChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = StudioSurface.copy(alpha = 0.98f),
        border = BorderStroke(1.dp, StudioBorder),
        shadowElevation = 8.dp,
        modifier = modifier.widthIn(max = 340.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Brush,
                        contentDescription = null,
                        tint = CobaltPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge,
                        color = SlateInk,
                    )
                }
                Text(
                    text = "${strokeWidth.toInt()} px",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateInkMuted,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                swatches.forEach { swatch ->
                    val isSelected = swatch.toArgb() == selectedArgb
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .border(
                                width = if (isSelected) 2.5.dp else 1.dp,
                                color = if (isSelected) CobaltPrimary else StudioBorder,
                                shape = CircleShape,
                            )
                            .padding(4.dp)
                            .clip(CircleShape)
                            .background(swatch.copy(alpha = 1f))
                            .clickable { onSelectColor(swatch.toArgb()) },
                    )
                }
            }

            HorizontalDivider(color = StudioBorder)

            Slider(
                value = strokeWidth,
                onValueChange = onWidthChange,
                valueRange = widthRange,
                colors = SliderDefaults.colors(
                    thumbColor = CobaltPrimary,
                    activeTrackColor = CobaltPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp),
            )
        }
    }
}
