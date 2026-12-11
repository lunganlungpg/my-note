package com.example.ui.canvas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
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
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.calligraphy.CalligraphyFontRenderer
import com.example.data.local.NoteRepository
import com.example.model.BuiltinCalligraphyFont
import com.example.model.CustomHandwritingFont
import com.example.model.DrawingTool
import com.example.model.EraserMode
import com.example.model.PaperStyle
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltOnContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.HighlighterColorSwatches
import com.example.ui.theme.PenColorSwatches
import com.example.ui.theme.SlateInk
import com.example.ui.theme.SlateInkMuted
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceVariant
import com.example.ui.theme.TargetRed

@Composable
fun CanvasTopToolbar(
    title: String,
    createdAt: Long,
    paperStyle: PaperStyle,
    activeTool: DrawingTool,
    penColorArgb: Int,
    penWidthPx: Float,
    calligraphyColorArgb: Int,
    calligraphyWidthPx: Float,
    activeCalligraphyFontId: String,
    autoCalligraphyEnabled: Boolean,
    useCalligraphyFontForMath: Boolean,
    customFonts: List<CustomHandwritingFont>,
    highlighterColorArgb: Int,
    highlighterWidthPx: Float,
    eraserMode: EraserMode,
    eraserSizeDp: Float,
    canUndo: Boolean,
    canRedo: Boolean,
    stylusOnlyMode: Boolean,
    dismissPopoversSignal: Int,
    onBackClick: () -> Unit,
    onTitleClick: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleStylusOnly: () -> Unit,
    onEnterFocusMode: () -> Unit,
    onSelectTool: (DrawingTool) -> Unit,
    onSelectPenColor: (Int) -> Unit,
    onPenWidthChange: (Float) -> Unit,
    onSelectCalligraphyColor: (Int) -> Unit,
    onCalligraphyWidthChange: (Float) -> Unit,
    onSelectCalligraphyFont: (String) -> Unit,
    onToggleAutoCalligraphy: (Boolean) -> Unit,
    onToggleCalligraphyForMath: (Boolean) -> Unit,
    onOpenFontStudio: () -> Unit,
    onSelectHighlighterColor: (Int) -> Unit,
    onHighlighterWidthChange: (Float) -> Unit,
    onSelectEraserMode: (EraserMode) -> Unit,
    onEraserSizeChange: (Float) -> Unit,
    onClearPageClick: () -> Unit,
    onSelectPaperStyle: (PaperStyle) -> Unit,
    onOpenAiStudio: () -> Unit = {},
    onOpenGraphOverlay: () -> Unit = {},
    onOpenUnitConverter: () -> Unit = {},
    onOpenCalendar: () -> Unit = {},
    dailyDateKey: String? = null,
    pendingCalendarCount: Int = 0,
    isCollapsedToBubble: Boolean = false,
    onToggleCollapseBubble: () -> Unit = {},
    onExportPdf: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPenPopover by remember { mutableStateOf(false) }
    var showCalligraphyPopover by remember { mutableStateOf(false) }
    var showHighlighterPopover by remember { mutableStateOf(false) }
    var showEraserPopover by remember { mutableStateOf(false) }
    var showPaperMenu by remember { mutableStateOf(false) }

    fun closeAllPopovers() {
        showPenPopover = false
        showCalligraphyPopover = false
        showHighlighterPopover = false
        showEraserPopover = false
    }

    // Smooth auto-dismiss popovers the instant the stylus/finger touches paper
    LaunchedEffect(dismissPopoversSignal) {
        if (dismissPopoversSignal > 0) {
            closeAllPopovers()
        }
    }

    if (isCollapsedToBubble) {
        val activeRingColor = when (activeTool) {
            DrawingTool.PEN -> Color(penColorArgb)
            DrawingTool.CALLIGRAPHY -> Color(calligraphyColorArgb)
            DrawingTool.HIGHLIGHTER -> Color(highlighterColorArgb).copy(alpha = 1f)
            DrawingTool.ERASER, DrawingTool.LASSO -> CobaltPrimary
        }
        Box(
            modifier = modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.TopStart,
        ) {
            Surface(
                onClick = onToggleCollapseBubble,
                shape = CircleShape,
                color = StudioSurface.copy(alpha = 0.96f),
                border = BorderStroke(2.dp, activeRingColor),
                shadowElevation = 8.dp,
                tonalElevation = 2.dp,
                modifier = Modifier
                    .size(50.dp)
                    .testTag("canvas_toolbar_bubble"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    when (activeTool) {
                        DrawingTool.PEN -> Icon(
                            imageVector = Icons.Filled.Create,
                            contentDescription = stringResource(R.string.cd_expand_toolbar_bubble),
                            tint = SlateInk,
                            modifier = Modifier.size(21.dp),
                        )
                        DrawingTool.CALLIGRAPHY -> Icon(
                            painter = painterResource(id = R.drawable.ic_calligraphy),
                            contentDescription = stringResource(R.string.cd_expand_toolbar_bubble),
                            tint = SlateInk,
                            modifier = Modifier.size(21.dp),
                        )
                        DrawingTool.HIGHLIGHTER -> Icon(
                            imageVector = Icons.Filled.BorderColor,
                            contentDescription = stringResource(R.string.cd_expand_toolbar_bubble),
                            tint = SlateInk,
                            modifier = Modifier.size(20.dp),
                        )
                        DrawingTool.ERASER -> Icon(
                            painter = painterResource(id = R.drawable.ic_eraser),
                            contentDescription = stringResource(R.string.cd_expand_toolbar_bubble),
                            tint = CobaltPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                        DrawingTool.LASSO -> Icon(
                            imageVector = Icons.Outlined.Gesture,
                            contentDescription = stringResource(R.string.cd_expand_toolbar_bubble),
                            tint = CobaltPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(7.dp)
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(CobaltPrimary)
                            .border(1.5.dp, Color.White, CircleShape),
                    )
                }
            }
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        // Tier 1: Compact Top Header Pill
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = StudioSurface.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, StudioBorder),
            shadowElevation = 4.dp,
            tonalElevation = 1.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 820.dp)
                .testTag("canvas_top_toolbar"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        closeAllPopovers()
                        onBackClick()
                    },
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("back_to_library_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back_to_library),
                        tint = SlateInk,
                        modifier = Modifier.size(19.dp),
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            closeAllPopovers()
                            onTitleClick()
                        }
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (!dailyDateKey.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = CobaltContainer,
                                modifier = Modifier.testTag("toolbar_daily_badge"),
                            ) {
                                Text(
                                    text = stringResource(R.string.badge_daily),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = CobaltOnContainer,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                        Text(
                            text = NoteRepository.formatShortDate(createdAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateInkMuted,
                            maxLines = 1,
                        )
                    }
                }

                IconButton(
                    onClick = onUndo,
                    enabled = canUndo,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("undo_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Undo,
                        contentDescription = stringResource(R.string.cd_undo),
                        tint = if (canUndo) SlateInk else SlateInkMuted.copy(alpha = 0.35f),
                        modifier = Modifier.size(19.dp),
                    )
                }

                IconButton(
                    onClick = onRedo,
                    enabled = canRedo,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("redo_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Redo,
                        contentDescription = stringResource(R.string.cd_redo),
                        tint = if (canRedo) SlateInk else SlateInkMuted.copy(alpha = 0.35f),
                        modifier = Modifier.size(19.dp),
                    )
                }

                IconButton(
                    onClick = {
                        closeAllPopovers()
                        onOpenAiStudio()
                    },
                    modifier = Modifier
                        .size(36.dp)
                        .padding(3.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(CobaltPrimary, Color(0xFF4F46E5)),
                            ),
                        )
                        .testTag("open_ai_studio_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = stringResource(R.string.cd_open_ai_studio),
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }

                IconButton(
                    onClick = {
                        closeAllPopovers()
                        onOpenSettings()
                    },
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = stringResource(R.string.cd_settings),
                        tint = SlateInk,
                        modifier = Modifier.size(18.dp),
                    )
                }

                IconButton(
                    onClick = {
                        closeAllPopovers()
                        onToggleCollapseBubble()
                    },
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(StudioSurfaceVariant)
                        .testTag("toolbar_collapse_bubble_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.UnfoldLess,
                        contentDescription = stringResource(R.string.cd_collapse_toolbar_bubble),
                        tint = CobaltPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // Tier 2: Compact Always-Visible Studio Dock
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = StudioSurface.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, StudioBorder),
            shadowElevation = 5.dp,
            tonalElevation = 1.dp,
            modifier = Modifier.testTag("canvas_tool_dock"),
        ) {
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToolVectorButton(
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
                        showCalligraphyPopover = false
                        showHighlighterPopover = false
                        showEraserPopover = false
                    },
                )

                ToolPainterButton(
                    painter = painterResource(id = R.drawable.ic_calligraphy),
                    contentDescription = stringResource(R.string.cd_tool_calligraphy),
                    selected = activeTool == DrawingTool.CALLIGRAPHY,
                    swatchColor = Color(calligraphyColorArgb),
                    testTag = "tool_calligraphy_button",
                    onClick = {
                        if (activeTool == DrawingTool.CALLIGRAPHY) {
                            showCalligraphyPopover = !showCalligraphyPopover
                        } else {
                            onSelectTool(DrawingTool.CALLIGRAPHY)
                            showCalligraphyPopover = true
                        }
                        showPenPopover = false
                        showHighlighterPopover = false
                        showEraserPopover = false
                    },
                )

                ToolVectorButton(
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
                        showCalligraphyPopover = false
                        showEraserPopover = false
                    },
                )

                ToolPainterButton(
                    painter = painterResource(id = R.drawable.ic_eraser),
                    contentDescription = stringResource(R.string.cd_tool_eraser),
                    selected = activeTool == DrawingTool.ERASER,
                    swatchColor = null,
                    testTag = "tool_eraser_button",
                    onClick = {
                        if (activeTool == DrawingTool.ERASER) {
                            showEraserPopover = !showEraserPopover
                        } else {
                            onSelectTool(DrawingTool.ERASER)
                            showEraserPopover = false
                        }
                        showPenPopover = false
                        showCalligraphyPopover = false
                        showHighlighterPopover = false
                    },
                )

                ToolVectorButton(
                    icon = Icons.Outlined.Gesture,
                    contentDescription = stringResource(R.string.cd_tool_lasso),
                    selected = activeTool == DrawingTool.LASSO,
                    swatchColor = null,
                    testTag = "tool_lasso_button",
                    onClick = {
                        closeAllPopovers()
                        onSelectTool(DrawingTool.LASSO)
                    },
                )

                ToolVectorButton(
                    icon = Icons.AutoMirrored.Filled.ShowChart,
                    contentDescription = stringResource(R.string.cd_open_graph),
                    selected = false,
                    swatchColor = null,
                    testTag = "graph_calculator_button",
                    onClick = {
                        closeAllPopovers()
                        onOpenGraphOverlay()
                    },
                )

                ToolVectorButton(
                    icon = Icons.Filled.SwapHoriz,
                    contentDescription = stringResource(R.string.cd_open_unit_converter),
                    selected = false,
                    swatchColor = null,
                    testTag = "unit_converter_button",
                    onClick = {
                        closeAllPopovers()
                        onOpenUnitConverter()
                    },
                )

                Box {
                    ToolVectorButton(
                        icon = Icons.Outlined.CalendarMonth,
                        contentDescription = stringResource(R.string.cd_open_calendar),
                        selected = !dailyDateKey.isNullOrBlank(),
                        swatchColor = null,
                        testTag = "calendar_button",
                        onClick = {
                            closeAllPopovers()
                            onOpenCalendar()
                        },
                    )
                    if (pendingCalendarCount > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 4.dp, end = 4.dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(TargetRed),
                        )
                    }
                }

                // Quick 1-tap favorite ink swatches (Goodnotes 6 / Samsung Notes dock ergonomics)
                if (activeTool == DrawingTool.PEN ||
                    activeTool == DrawingTool.CALLIGRAPHY ||
                    activeTool == DrawingTool.HIGHLIGHTER
                ) {
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .width(1.dp)
                            .height(22.dp)
                            .background(StudioBorder),
                    )
                    val quickSwatches = if (activeTool == DrawingTool.HIGHLIGHTER) {
                        HighlighterColorSwatches.take(3)
                    } else {
                        PenColorSwatches.take(3)
                    }
                    val currentSwatchArgb = when (activeTool) {
                        DrawingTool.HIGHLIGHTER -> highlighterColorArgb
                        DrawingTool.CALLIGRAPHY -> calligraphyColorArgb
                        else -> penColorArgb
                    }
                    quickSwatches.forEachIndexed { idx, swatch ->
                        val isSelected = swatch.toArgb() == currentSwatchArgb
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable {
                                    when (activeTool) {
                                        DrawingTool.HIGHLIGHTER -> onSelectHighlighterColor(swatch.toArgb())
                                        DrawingTool.CALLIGRAPHY -> onSelectCalligraphyColor(swatch.toArgb())
                                        else -> onSelectPenColor(swatch.toArgb())
                                    }
                                }
                                .testTag("dock_quick_swatch_$idx"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (isSelected) 22.dp else 18.dp)
                                    .clip(CircleShape)
                                    .border(
                                        width = if (isSelected) 2.dp else 1.dp,
                                        color = if (isSelected) CobaltPrimary else StudioBorder,
                                        shape = CircleShape,
                                    )
                                    .padding(2.dp)
                                    .clip(CircleShape)
                                    .background(swatch.copy(alpha = 1f)),
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .padding(horizontal = 2.dp)
                        .width(1.dp)
                        .height(22.dp)
                        .background(StudioBorder),
                )

                Box {
                    IconButton(
                        onClick = {
                            closeAllPopovers()
                            showPaperMenu = true
                        },
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("paper_style_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.GridOn,
                            contentDescription = stringResource(R.string.cd_paper_style),
                            tint = SlateInk,
                            modifier = Modifier.size(19.dp),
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

                IconButton(
                    onClick = {
                        closeAllPopovers()
                        onToggleStylusOnly()
                    },
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(if (stylusOnlyMode) CobaltContainer else Color.Transparent)
                        .testTag("stylus_only_toggle_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.TouchApp,
                        contentDescription = stringResource(R.string.cd_stylus_only_mode),
                        tint = if (stylusOnlyMode) CobaltPrimary else SlateInkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }

                IconButton(
                    onClick = {
                        closeAllPopovers()
                        onEnterFocusMode()
                    },
                    modifier = Modifier
                        .size(38.dp)
                        .testTag("focus_mode_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Fullscreen,
                        contentDescription = stringResource(R.string.cd_focus_mode),
                        tint = SlateInk,
                        modifier = Modifier.size(19.dp),
                    )
                }

                IconButton(
                    onClick = {
                        closeAllPopovers()
                        onExportPdf()
                    },
                    modifier = Modifier
                        .size(38.dp)
                        .testTag("export_pdf_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PictureAsPdf,
                        contentDescription = stringResource(R.string.cd_export_pdf),
                        tint = SlateInk,
                        modifier = Modifier.size(18.dp),
                    )
                }

                IconButton(
                    onClick = {
                        closeAllPopovers()
                        onClearPageClick()
                    },
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("clear_page_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteSweep,
                        contentDescription = stringResource(R.string.cd_clear_page),
                        tint = SlateInk,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }

        // Pen Options Popover
        AnimatedVisibility(
            visible = showPenPopover,
            enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) + expandVertically(spring()),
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
            )
        }

        // Real-Time Calligraphy & Personal Handwriting Studio Popover
        AnimatedVisibility(
            visible = showCalligraphyPopover,
            enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) + expandVertically(spring()),
            exit = fadeOut() + shrinkVertically(),
        ) {
            CalligraphyOptionsPopover(
                activeFontId = activeCalligraphyFontId,
                autoConvertEnabled = autoCalligraphyEnabled,
                useForMath = useCalligraphyFontForMath,
                customFonts = customFonts,
                selectedColorArgb = calligraphyColorArgb,
                strokeWidth = calligraphyWidthPx,
                onSelectFont = onSelectCalligraphyFont,
                onToggleAutoConvert = onToggleAutoCalligraphy,
                onToggleUseForMath = onToggleCalligraphyForMath,
                onSelectColor = onSelectCalligraphyColor,
                onWidthChange = onCalligraphyWidthChange,
                onOpenFontStudio = {
                    showCalligraphyPopover = false
                    onOpenFontStudio()
                },
            )
        }

        // Highlighter Popover
        AnimatedVisibility(
            visible = showHighlighterPopover,
            enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) + expandVertically(spring()),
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
            )
        }

        // Eraser Popover
        AnimatedVisibility(
            visible = showEraserPopover,
            enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) + expandVertically(spring()),
            exit = fadeOut() + shrinkVertically(),
        ) {
            EraserOptionsPopover(
                eraserMode = eraserMode,
                eraserSizeDp = eraserSizeDp,
                onSelectMode = onSelectEraserMode,
                onSizeChange = onEraserSizeChange,
                onClearPageClick = {
                    showEraserPopover = false
                    onClearPageClick()
                },
            )
        }
    }
}

@Composable
private fun CalligraphyOptionsPopover(
    activeFontId: String,
    autoConvertEnabled: Boolean,
    useForMath: Boolean,
    customFonts: List<CustomHandwritingFont>,
    selectedColorArgb: Int,
    strokeWidth: Float,
    onSelectFont: (String) -> Unit,
    onToggleAutoConvert: (Boolean) -> Unit,
    onToggleUseForMath: (Boolean) -> Unit,
    onSelectColor: (Int) -> Unit,
    onWidthChange: (Float) -> Unit,
    onOpenFontStudio: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = StudioSurface.copy(alpha = 0.98f),
        border = BorderStroke(1.dp, StudioBorder),
        shadowElevation = 9.dp,
        modifier = modifier
            .fillMaxWidth(0.95f)
            .widthIn(max = 390.dp)
            .testTag("calligraphy_options_popover"),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header + Add My Handwriting Font button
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
                        painter = painterResource(id = R.drawable.ic_calligraphy),
                        contentDescription = null,
                        tint = CobaltPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.calligraphy_studio_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = SlateInk,
                    )
                }

                Surface(
                    onClick = onOpenFontStudio,
                    shape = RoundedCornerShape(14.dp),
                    color = CobaltContainer,
                    modifier = Modifier.testTag("open_my_handwriting_studio_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = null,
                            tint = CobaltPrimary,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = stringResource(R.string.action_my_handwriting),
                            style = MaterialTheme.typography.labelMedium,
                            color = CobaltOnContainer,
                        )
                    }
                }
            }

            // Horizontal Scrollable Gallery: User's Custom Fonts first, then 7 Built-in Calligraphy Fonts
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                customFonts.forEach { custom ->
                    val isSelected = activeFontId == custom.fontId
                    Surface(
                        onClick = { onSelectFont(custom.fontId) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) CobaltContainer else StudioSurfaceVariant,
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) CobaltPrimary else StudioBorder,
                        ),
                        modifier = Modifier.testTag("font_chip_custom_${custom.id}"),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = custom.name,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isSelected) CobaltOnContainer else SlateInk,
                                maxLines = 1,
                            )
                            Text(
                                text = if (custom.isImportedTtf) "Imported Font" else "My Hand (${custom.glyphs.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = CobaltPrimary,
                            )
                        }
                    }
                }

                BuiltinCalligraphyFont.entries.forEach { font ->
                    val isSelected = activeFontId == font.id
                    val fontFamily = remember(font) {
                        runCatching { FontFamily(Font(CalligraphyFontRenderer.fontResFor(font))) }
                            .getOrDefault(FontFamily.Serif)
                    }
                    Surface(
                        onClick = { onSelectFont(font.id) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) CobaltContainer else StudioSurfaceVariant,
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) CobaltPrimary else StudioBorder,
                        ),
                        modifier = Modifier.testTag("font_chip_${font.name.lowercase()}"),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = font.displayName,
                                fontFamily = fontFamily,
                                fontSize = 20.sp,
                                color = if (isSelected) CobaltOnContainer else SlateInk,
                                maxLines = 1,
                            )
                            Text(
                                text = font.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateInkMuted,
                            )
                        }
                    }
                }
            }

            // Ink Color Swatches
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PenColorSwatches.forEach { swatch ->
                    val isSelected = swatch.toArgb() == selectedColorArgb
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .border(
                                width = if (isSelected) 2.5.dp else 1.dp,
                                color = if (isSelected) CobaltPrimary else StudioBorder,
                                shape = CircleShape,
                            )
                            .padding(4.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .clickable { onSelectColor(swatch.toArgb()) },
                    )
                }
            }

            // Nib Width Slider
            Slider(
                value = strokeWidth,
                onValueChange = onWidthChange,
                valueRange = 3f..20f,
                colors = SliderDefaults.colors(
                    thumbColor = CobaltPrimary,
                    activeTrackColor = CobaltPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp),
            )

            HorizontalDivider(color = StudioBorder)

            // Real-Time Doodle Conversion Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.calligraphy_autoconvert_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = SlateInk,
                    )
                    Text(
                        text = stringResource(R.string.calligraphy_autoconvert_desc),
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateInkMuted,
                    )
                }
                Switch(
                    checked = autoConvertEnabled,
                    onCheckedChange = onToggleAutoConvert,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = CobaltPrimary,
                    ),
                    modifier = Modifier.testTag("calligraphy_autoconvert_switch"),
                )
            }

            // Use Selected Font for Math Answers Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.calligraphy_use_for_math),
                    style = MaterialTheme.typography.labelMedium,
                    color = SlateInk,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = useForMath,
                    onCheckedChange = onToggleUseForMath,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = CobaltPrimary,
                    ),
                    modifier = Modifier.testTag("calligraphy_for_math_switch"),
                )
            }
        }
    }
}

@Composable
private fun ToolVectorButton(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    swatchColor: Color?,
    testTag: String,
    onClick: () -> Unit,
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) CobaltContainer else Color.Transparent,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "tool_bg",
    )
    val tintColor by animateColorAsState(
        targetValue = if (selected) CobaltPrimary else SlateInk,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "tool_tint",
    )

    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(bgColor)
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tintColor,
            modifier = Modifier.size(19.dp),
        )
        if (swatchColor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 5.dp)
                    .size(width = 14.dp, height = 2.5.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(swatchColor),
            )
        }
    }
}

@Composable
private fun ToolPainterButton(
    painter: Painter,
    contentDescription: String,
    selected: Boolean,
    swatchColor: Color?,
    testTag: String,
    onClick: () -> Unit,
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) CobaltContainer else Color.Transparent,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "painter_tool_bg",
    )
    val tintColor by animateColorAsState(
        targetValue = if (selected) CobaltPrimary else SlateInk,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "painter_tool_tint",
    )

    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(bgColor)
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painter,
            contentDescription = contentDescription,
            tint = tintColor,
            modifier = Modifier.size(19.dp),
        )
        if (swatchColor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 5.dp)
                    .size(width = 14.dp, height = 2.5.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(swatchColor),
            )
        } else if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 5.dp)
                    .size(width = 12.dp, height = 2.5.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(CobaltPrimary),
            )
        }
    }
}

@Composable
private fun EraserOptionsPopover(
    eraserMode: EraserMode,
    eraserSizeDp: Float,
    onSelectMode: (EraserMode) -> Unit,
    onSizeChange: (Float) -> Unit,
    onClearPageClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = StudioSurface.copy(alpha = 0.98f),
        border = BorderStroke(1.dp, StudioBorder),
        shadowElevation = 8.dp,
        modifier = modifier
            .widthIn(max = 330.dp)
            .testTag("eraser_options_popover"),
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
                        painter = painterResource(id = R.drawable.ic_eraser),
                        contentDescription = null,
                        tint = CobaltPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.eraser_options_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = SlateInk,
                    )
                }
                Text(
                    text = "${eraserSizeDp.toInt()} dp",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateInkMuted,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EraserMode.entries.forEach { mode ->
                    FilterChip(
                        selected = eraserMode == mode,
                        onClick = { onSelectMode(mode) },
                        label = { Text(mode.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CobaltContainer,
                            selectedLabelColor = CobaltOnContainer,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("eraser_mode_${mode.name.lowercase()}"),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.eraser_size_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = SlateInkMuted,
                )
                Slider(
                    value = eraserSizeDp,
                    onValueChange = onSizeChange,
                    valueRange = 10f..44f,
                    colors = SliderDefaults.colors(
                        thumbColor = CobaltPrimary,
                        activeTrackColor = CobaltPrimary,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(28.dp)
                        .testTag("eraser_size_slider"),
                )
                Box(
                    modifier = Modifier.size(34.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size((eraserSizeDp * 0.72f).dp.coerceIn(10.dp, 32.dp))
                            .clip(CircleShape)
                            .background(CobaltPrimary.copy(alpha = 0.14f))
                            .border(1.5.dp, CobaltPrimary, CircleShape),
                    )
                }
            }

            HorizontalDivider(color = StudioBorder)

            OutlinedButton(
                onClick = onClearPageClick,
                border = BorderStroke(1.dp, TargetRed.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("eraser_popover_clear_page"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteSweep,
                    contentDescription = null,
                    tint = TargetRed,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.action_clear_entire_page),
                    color = TargetRed,
                )
            }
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

            // 1-Tap Nib Thickness Presets (Fine / Med / Bold) + Live Weight Preview
            val presets = remember(widthRange) {
                val span = widthRange.endInclusive - widthRange.start
                listOf(
                    "Fine" to (widthRange.start + span * 0.16f),
                    "Med" to (widthRange.start + span * 0.42f),
                    "Bold" to (widthRange.start + span * 0.78f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                presets.forEach { (label, presetVal) ->
                    val isNear = kotlin.math.abs(strokeWidth - presetVal) < 1.8f
                    FilterChip(
                        selected = isNear,
                        onClick = { onWidthChange(presetVal) },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CobaltContainer,
                            selectedLabelColor = CobaltOnContainer,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Slider(
                    value = strokeWidth,
                    onValueChange = onWidthChange,
                    valueRange = widthRange,
                    colors = SliderDefaults.colors(
                        thumbColor = CobaltPrimary,
                        activeTrackColor = CobaltPrimary,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(28.dp),
                )
                Box(
                    modifier = Modifier.size(30.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val dotDp = (strokeWidth * 0.72f).dp.coerceIn(4.dp, 24.dp)
                    Box(
                        modifier = Modifier
                            .size(dotDp)
                            .clip(CircleShape)
                            .background(Color(selectedArgb).copy(alpha = 1f)),
                    )
                }
            }
        }
    }
}
