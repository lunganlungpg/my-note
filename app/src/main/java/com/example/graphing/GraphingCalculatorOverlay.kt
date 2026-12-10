package com.example.graphing

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Functions
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.Point
import com.example.model.Stroke
import com.example.model.computeBounds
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
import com.example.ui.theme.StudioSurfaceVariant
import com.example.ui.theme.TargetRed
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

private val QuickMathTokens: List<String> = listOf(
    "x", "y", "=", "+", "-", "*", "/", "^", "²", "√(", "π", "sin(", "cos(", "tan(", "ln(", "|", "(", ")",
)

@Composable
fun GraphingCalculatorOverlay(
    uiState: GraphingUiState,
    hasPairedAi: Boolean,
    hasCanvasInk: Boolean,
    onClose: () -> Unit,
    onToggleExpanded: () -> Unit,
    onSelectTab: (GraphingInputTab) -> Unit,
    onViewportChange: (GraphViewport) -> Unit,
    onStepZoom: (Double, Float, Float) -> Unit,
    onResetView: () -> Unit,
    onToggleTrace: () -> Unit,
    onToggleKeyPoints: () -> Unit,
    onSelectEquation: (String) -> Unit,
    onAddEquation: (String) -> Unit,
    onUpdateEquationText: (String, String) -> Unit,
    onToggleEquationVisibility: (String) -> Unit,
    onCycleEquationColor: (String) -> Unit,
    onRemoveEquation: (String) -> Unit,
    onSetParameter: (String, Float) -> Unit,
    onApplyPreset: (GraphPreset) -> Unit,
    onScheduleInkRecognition: (List<Stroke>) -> Unit,
    onRecognizeInkNow: (List<Stroke>) -> Unit,
    onPlotFromCanvasPage: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = uiState.isOpen) {
        onClose()
    }

    val inkPadStrokes = remember { mutableStateListOf<Stroke>() }

    AnimatedVisibility(
        visible = uiState.isOpen,
        enter = fadeIn(spring()) + slideInVertically(spring()) { it / 3 },
        exit = fadeOut() + slideOutVertically { it / 3 },
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.28f))
                    .pointerInput(Unit) {
                        detectTapGestures { onClose() }
                    },
            )
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 920.dp)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                val maxSheetH = maxHeight
                val sheetHeightFraction = if (uiState.isExpanded) 0.96f else 0.80f
                val isWideTablet = maxWidth >= 680.dp

                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = StudioSurface,
                    border = BorderStroke(1.dp, StudioBorder),
                    shadowElevation = 14.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxSheetH * sheetHeightFraction)
                        .pointerInput(Unit) { detectTapGestures { } }
                        .testTag("graphing_calculator_overlay"),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        GraphingHeaderBar(
                            uiState = uiState,
                            onToggleExpanded = onToggleExpanded,
                            onClose = onClose,
                        )

                        HorizontalDivider(color = StudioBorder)

                        if (isWideTablet) {
                            // Tablet split view: interactive coordinate plane on left, handwriting/equations on right
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f, fill = false)
                                    .heightIn(min = 380.dp, max = 560.dp),
                            ) {
                                GraphPlotCanvas(
                                    equations = uiState.equations,
                                    selectedEquationId = uiState.selectedEquationId,
                                    parameters = uiState.parameters,
                                    viewport = uiState.viewport,
                                    traceEnabled = uiState.traceEnabled,
                                    showKeyPoints = uiState.showKeyPoints,
                                    onViewportChange = onViewportChange,
                                    onStepZoom = onStepZoom,
                                    onResetView = onResetView,
                                    onToggleTrace = onToggleTrace,
                                    onToggleKeyPoints = onToggleKeyPoints,
                                    modifier = Modifier
                                        .weight(1.25f)
                                        .fillMaxHeight(),
                                )
                                Box(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .fillMaxHeight()
                                        .background(StudioBorder),
                                )
                                GraphingControlsPane(
                                    uiState = uiState,
                                    hasPairedAi = hasPairedAi,
                                    hasCanvasInk = hasCanvasInk,
                                    inkPadStrokes = inkPadStrokes,
                                    onSelectTab = onSelectTab,
                                    onSelectEquation = onSelectEquation,
                                    onAddEquation = onAddEquation,
                                    onUpdateEquationText = onUpdateEquationText,
                                    onToggleEquationVisibility = onToggleEquationVisibility,
                                    onCycleEquationColor = onCycleEquationColor,
                                    onRemoveEquation = onRemoveEquation,
                                    onSetParameter = onSetParameter,
                                    onApplyPreset = onApplyPreset,
                                    onScheduleInkRecognition = onScheduleInkRecognition,
                                    onRecognizeInkNow = onRecognizeInkNow,
                                    onPlotFromCanvasPage = onPlotFromCanvasPage,
                                    onOpenSettings = onOpenSettings,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                )
                            }
                        } else {
                            // Phone vertical stack: crisp 2D plane on top, live handwriting/equations deck below
                            val sheetMaxH = maxSheetH * sheetHeightFraction
                            val availableBodyH = (sheetMaxH - 60.dp).coerceAtLeast(220.dp)
                            val plotHeight = (availableBodyH * (if (uiState.isExpanded) 0.50f else 0.44f))
                                .coerceIn(150.dp, 310.dp)
                            GraphPlotCanvas(
                                equations = uiState.equations,
                                selectedEquationId = uiState.selectedEquationId,
                                parameters = uiState.parameters,
                                viewport = uiState.viewport,
                                traceEnabled = uiState.traceEnabled,
                                showKeyPoints = uiState.showKeyPoints,
                                onViewportChange = onViewportChange,
                                onStepZoom = onStepZoom,
                                onResetView = onResetView,
                                onToggleTrace = onToggleTrace,
                                onToggleKeyPoints = onToggleKeyPoints,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(plotHeight),
                            )

                            HorizontalDivider(color = StudioBorder)

                            GraphingControlsPane(
                                uiState = uiState,
                                hasPairedAi = hasPairedAi,
                                hasCanvasInk = hasCanvasInk,
                                inkPadStrokes = inkPadStrokes,
                                onSelectTab = onSelectTab,
                                onSelectEquation = onSelectEquation,
                                onAddEquation = onAddEquation,
                                onUpdateEquationText = onUpdateEquationText,
                                onToggleEquationVisibility = onToggleEquationVisibility,
                                onCycleEquationColor = onCycleEquationColor,
                                onRemoveEquation = onRemoveEquation,
                                onSetParameter = onSetParameter,
                                onApplyPreset = onApplyPreset,
                                onScheduleInkRecognition = onScheduleInkRecognition,
                                onRecognizeInkNow = onRecognizeInkNow,
                                onPlotFromCanvasPage = onPlotFromCanvasPage,
                                onOpenSettings = onOpenSettings,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f, fill = false)
                                    .heightIn(max = (availableBodyH - plotHeight).coerceAtLeast(150.dp)),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GraphingHeaderBar(
    uiState: GraphingUiState,
    onToggleExpanded: () -> Unit,
    onClose: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = CobaltContainer,
            modifier = Modifier.size(34.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ShowChart,
                    contentDescription = null,
                    tint = CobaltPrimary,
                    modifier = Modifier.size(19.dp),
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "2D Graphing Calculator",
                style = MaterialTheme.typography.titleSmall,
                color = SlateInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = when {
                uiState.isRecognizingHandwriting -> "Reading handwritten equation…"
                !uiState.statusMessage.isNullOrBlank() -> uiState.statusMessage
                else -> {
                    val activeCount = uiState.equations.count { it.visible && it.parsedEquation != null }
                    if (activeCount == 1) "1 live curve · write or edit equations" else "$activeCount live curves · write or edit equations"
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (uiState.isRecognizingHandwriting) CobaltPrimary else SlateInkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (uiState.isRecognizingHandwriting) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = CobaltPrimary,
            )
        } else if (uiState.lastRecognitionLatencyMs != null) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = EmeraldContainer,
            ) {
                Text(
                    text = "${uiState.lastRecognitionLatencyMs}ms",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = EmeraldSuccess,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
        }

        IconButton(
            onClick = onToggleExpanded,
            modifier = Modifier
                .size(40.dp)
                .testTag("graph_expand_toggle_button"),
        ) {
            Icon(
                imageVector = if (uiState.isExpanded) Icons.Filled.CloseFullscreen else Icons.Filled.OpenInFull,
                contentDescription = if (uiState.isExpanded) "Compact view" else "Expand graph",
                tint = SlateInkMuted,
                modifier = Modifier.size(18.dp),
            )
        }

        IconButton(
            onClick = onClose,
            modifier = Modifier
                .size(40.dp)
                .testTag("graph_close_button"),
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "Close graphing overlay",
                tint = SlateInk,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun GraphingControlsPane(
    uiState: GraphingUiState,
    hasPairedAi: Boolean,
    hasCanvasInk: Boolean,
    inkPadStrokes: MutableList<Stroke>,
    onSelectTab: (GraphingInputTab) -> Unit,
    onSelectEquation: (String) -> Unit,
    onAddEquation: (String) -> Unit,
    onUpdateEquationText: (String, String) -> Unit,
    onToggleEquationVisibility: (String) -> Unit,
    onCycleEquationColor: (String) -> Unit,
    onRemoveEquation: (String) -> Unit,
    onSetParameter: (String, Float) -> Unit,
    onApplyPreset: (GraphPreset) -> Unit,
    onScheduleInkRecognition: (List<Stroke>) -> Unit,
    onRecognizeInkNow: (List<Stroke>) -> Unit,
    onPlotFromCanvasPage: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(StudioSurface)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Mode Switcher Row: [Handwrite Pad] | [Equations & Sliders] + [From Note Page]
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            GraphModeTabChip(
                label = "Handwrite",
                icon = Icons.Filled.Draw,
                selected = uiState.activeTab == GraphingInputTab.INK_PAD,
                onClick = { onSelectTab(GraphingInputTab.INK_PAD) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("graph_ink_pad_tab"),
            )
            GraphModeTabChip(
                label = "Equations (${uiState.equations.size})",
                icon = Icons.Filled.Functions,
                selected = uiState.activeTab == GraphingInputTab.EQUATIONS,
                onClick = { onSelectTab(GraphingInputTab.EQUATIONS) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("graph_equations_tab"),
            )
            Surface(
                onClick = onPlotFromCanvasPage,
                shape = RoundedCornerShape(14.dp),
                color = if (hasCanvasInk) CobaltContainer else StudioSurfaceVariant,
                border = BorderStroke(1.dp, if (hasCanvasInk) CobaltPrimary.copy(alpha = 0.4f) else StudioBorder),
                modifier = Modifier.testTag("graph_import_page_button"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = if (hasCanvasInk) CobaltPrimary else SlateInkMuted,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Page",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (hasCanvasInk) CobaltOnContainer else SlateInkMuted,
                    )
                }
            }
        }

        if (uiState.activeTab == GraphingInputTab.INK_PAD) {
            HandwritingGraphPadSection(
                uiState = uiState,
                hasPairedAi = hasPairedAi,
                inkPadStrokes = inkPadStrokes,
                onScheduleInkRecognition = onScheduleInkRecognition,
                onRecognizeInkNow = onRecognizeInkNow,
                onSwitchToEquations = { onSelectTab(GraphingInputTab.EQUATIONS) },
                onSelectEquation = { id ->
                    onSelectEquation(id)
                    onSelectTab(GraphingInputTab.EQUATIONS)
                },
                onOpenSettings = onOpenSettings,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
            )
        } else {
            EquationsAndSlidersSection(
                uiState = uiState,
                onSelectEquation = onSelectEquation,
                onAddEquation = onAddEquation,
                onUpdateEquationText = onUpdateEquationText,
                onToggleEquationVisibility = onToggleEquationVisibility,
                onCycleEquationColor = onCycleEquationColor,
                onRemoveEquation = onRemoveEquation,
                onSetParameter = onSetParameter,
                onApplyPreset = onApplyPreset,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
            )
        }
    }
}

@Composable
private fun GraphModeTabChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) CobaltPrimary else StudioSurfaceVariant,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) Color.White else SlateInkSecondaryOrDefault(),
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) Color.White else SlateInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SlateInkSecondaryOrDefault(): Color = SlateInkMuted

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun HandwritingGraphPadSection(
    uiState: GraphingUiState,
    hasPairedAi: Boolean,
    inkPadStrokes: MutableList<Stroke>,
    onScheduleInkRecognition: (List<Stroke>) -> Unit,
    onRecognizeInkNow: (List<Stroke>) -> Unit,
    onSwitchToEquations: () -> Unit,
    onSelectEquation: (String) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val activePoints = remember { mutableStateListOf<Point>() }
    var activeStrokeVersion by remember { mutableStateOf(0) }

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!hasPairedAi) {
            Surface(
                onClick = onOpenSettings,
                shape = RoundedCornerShape(12.dp),
                color = CobaltContainer.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, CobaltPrimary.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Key,
                        contentDescription = null,
                        tint = CobaltPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Pair an AI key in Settings for handwriting-to-graph, or tap Equations to type & plot offline",
                        style = MaterialTheme.typography.labelSmall,
                        color = CobaltOnContainer,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Real-Time Ink Scratchpad
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(StudioPaper)
                .border(1.dp, StudioBorder, RoundedCornerShape(16.dp)),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("graph_handwriting_pad")
                    .pointerInteropFilter { event ->
                        when (event.actionMasked) {
                            android.view.MotionEvent.ACTION_DOWN -> {
                                activePoints.clear()
                                activePoints.add(Point(event.x, event.y, System.currentTimeMillis()))
                                activeStrokeVersion++
                                true
                            }
                            android.view.MotionEvent.ACTION_MOVE -> {
                                val last = activePoints.lastOrNull()
                                if (last == null || kotlin.math.hypot(
                                        (event.x - last.x).toDouble(),
                                        (event.y - last.y).toDouble(),
                                    ) >= 2.0
                                ) {
                                    activePoints.add(Point(event.x, event.y, System.currentTimeMillis()))
                                    activeStrokeVersion++
                                }
                                true
                            }
                            android.view.MotionEvent.ACTION_UP -> {
                                if (activePoints.isNotEmpty()) {
                                    val pts = activePoints.toList()
                                    val stroke = Stroke(
                                        id = UUID.randomUUID().toString(),
                                        points = pts,
                                        color = 0xFF1A1D23.toInt(),
                                        width = 3.2f * density,
                                        bounds = computeBounds(pts),
                                    )
                                    inkPadStrokes.add(stroke)
                                    activePoints.clear()
                                    activeStrokeVersion++
                                    onScheduleInkRecognition(inkPadStrokes.toList())
                                }
                                true
                            }
                            android.view.MotionEvent.ACTION_CANCEL -> {
                                activePoints.clear()
                                activeStrokeVersion++
                                true
                            }
                            else -> false
                        }
                    },
            ) {
                @Suppress("UNUSED_EXPRESSION")
                activeStrokeVersion

                // Subtle drafting guide lines
                val midY = size.height * 0.5f
                drawLine(
                    color = CobaltPrimary.copy(alpha = 0.14f),
                    start = Offset(12f, midY),
                    end = Offset(size.width - 12f, midY),
                    strokeWidth = 1.2f,
                )

                val strokeStyle = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 3.2f * density,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                )

                fun renderPoints(pts: List<Point>) {
                    if (pts.isEmpty()) return
                    if (pts.size == 1) {
                        drawCircle(
                            color = SlateInk,
                            radius = 1.8f * density,
                            center = Offset(pts[0].x, pts[0].y),
                        )
                        return
                    }
                    val path = Path().apply {
                        moveTo(pts[0].x, pts[0].y)
                        for (i in 1 until pts.size) {
                            val prev = pts[i - 1]
                            val curr = pts[i]
                            quadraticTo(prev.x, prev.y, (prev.x + curr.x) * 0.5f, (prev.y + curr.y) * 0.5f)
                        }
                        lineTo(pts.last().x, pts.last().y)
                    }
                    drawPath(path = path, color = SlateInk, style = strokeStyle)
                }

                for (s in inkPadStrokes) {
                    renderPoints(s.points)
                }
                if (activePoints.isNotEmpty()) {
                    renderPoints(activePoints)
                }
            }

            if (inkPadStrokes.isEmpty() && activePoints.isEmpty()) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Write an equation here (e.g. y = x² - 2 or x² + y² = 9)",
                        style = MaterialTheme.typography.labelMedium,
                        color = SlateInkMuted.copy(alpha = 0.85f),
                    )
                    Text(
                        text = "Auto-plots in real time when you lift your pen",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateInkMuted.copy(alpha = 0.65f),
                    )
                }
            }
        }

        // Ink Pad Action Row + Live Plotted Equation Pills
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                onClick = { onRecognizeInkNow(inkPadStrokes.toList()) },
                shape = RoundedCornerShape(12.dp),
                color = CobaltPrimary,
                modifier = Modifier.testTag("graph_recognize_ink_button"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ShowChart,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "Plot Ink",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                    )
                }
            }

            Surface(
                onClick = {
                    inkPadStrokes.clear()
                    activePoints.clear()
                    activeStrokeVersion++
                },
                shape = RoundedCornerShape(12.dp),
                color = StudioSurfaceVariant,
                modifier = Modifier.testTag("graph_clear_ink_button"),
            ) {
                Text(
                    text = "Clear Pad",
                    style = MaterialTheme.typography.labelMedium,
                    color = SlateInk,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            TextButton(onClick = onSwitchToEquations) {
                Text(
                    text = "Presets & Keys",
                    style = MaterialTheme.typography.labelMedium,
                    color = CobaltPrimary,
                )
            }
        }

        // Quick Plotted Chips (tap any chip to edit or inspect)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            uiState.equations.forEach { entry ->
                Surface(
                    onClick = { onSelectEquation(entry.id) },
                    shape = RoundedCornerShape(12.dp),
                    color = StudioSurfaceVariant,
                    border = BorderStroke(
                        1.dp,
                        if (entry.errorMessage != null) TargetRed.copy(alpha = 0.6f) else Color(entry.colorArgb).copy(alpha = 0.5f),
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(Color(entry.colorArgb)),
                        )
                        Text(
                            text = entry.expressionText.ifBlank { "(empty)" },
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono),
                            color = SlateInk,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EquationsAndSlidersSection(
    uiState: GraphingUiState,
    onSelectEquation: (String) -> Unit,
    onAddEquation: (String) -> Unit,
    onUpdateEquationText: (String, String) -> Unit,
    onToggleEquationVisibility: (String) -> Unit,
    onCycleEquationColor: (String) -> Unit,
    onRemoveEquation: (String) -> Unit,
    onSetParameter: (String, Float) -> Unit,
    onApplyPreset: (GraphPreset) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Quick Math Token Strip (appends into selected or creates new equation)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            QuickMathTokens.forEach { token ->
                Surface(
                    onClick = {
                        val target = uiState.equations.firstOrNull { it.id == uiState.selectedEquationId }
                            ?: uiState.equations.lastOrNull()
                        if (target != null) {
                            onUpdateEquationText(target.id, target.expressionText + token)
                        } else {
                            onAddEquation(token)
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    color = StudioSurfaceVariant,
                    border = BorderStroke(1.dp, StudioBorder),
                ) {
                    Text(
                        text = token,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = SlateInk,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // Equation Entries List
        uiState.equations.forEachIndexed { index, entry ->
            val isSelected = entry.id == uiState.selectedEquationId
            val curveColor = Color(entry.colorArgb)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (isSelected) CobaltContainer.copy(alpha = 0.25f) else StudioSurfaceVariant,
                border = BorderStroke(
                    width = if (isSelected) 1.5.dp else 1.dp,
                    color = when {
                        entry.errorMessage != null && entry.expressionText.isNotBlank() -> TargetRed.copy(alpha = 0.65f)
                        isSelected -> curveColor
                        else -> StudioBorder
                    },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectEquation(entry.id) }
                    .testTag("graph_equation_row_$index"),
            ) {
                Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(curveColor.copy(alpha = if (entry.visible) 1f else 0.25f))
                                .border(2.dp, Color.White, CircleShape)
                                .clickable { onCycleEquationColor(entry.id) }
                                .testTag("graph_color_dot_$index"),
                        )

                        BasicTextField(
                            value = entry.expressionText,
                            onValueChange = { onUpdateEquationText(entry.id, it) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = JetBrainsMono,
                                color = SlateInk,
                            ),
                            cursorBrush = SolidColor(CobaltPrimary),
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = 4.dp)
                                .testTag("graph_equation_input_$index"),
                            decorationBox = { innerTextField ->
                                if (entry.expressionText.isEmpty()) {
                                    Text(
                                        text = "y = x^2 - 2 or x^2 + y^2 = 9",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                        color = SlateInkMuted.copy(alpha = 0.6f),
                                    )
                                }
                                innerTextField()
                            },
                        )

                        IconButton(
                            onClick = { onToggleEquationVisibility(entry.id) },
                            modifier = Modifier
                                .size(34.dp)
                                .testTag("graph_visibility_button_$index"),
                        ) {
                            Icon(
                                imageVector = if (entry.visible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                contentDescription = if (entry.visible) "Hide curve" else "Show curve",
                                tint = if (entry.visible) curveColor else SlateInkMuted,
                                modifier = Modifier.size(17.dp),
                            )
                        }

                        IconButton(
                            onClick = { onRemoveEquation(entry.id) },
                            modifier = Modifier
                                .size(34.dp)
                                .testTag("graph_delete_equation_button_$index"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = "Remove equation",
                                tint = SlateInkMuted,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }

                    if (entry.errorMessage != null && entry.expressionText.isNotBlank()) {
                        Text(
                            text = entry.errorMessage.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = TargetRed,
                            modifier = Modifier.padding(start = 30.dp, top = 2.dp),
                        )
                    }
                }
            }
        }

        // Dynamic Parameter Sliders (auto-created whenever an equation contains a, b, k, etc.)
        if (uiState.parameters.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = StudioPaper,
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("graph_parameters_card"),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    uiState.parameters.forEach { (name, value) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "$name = ${String.format(Locale.US, "%.2f", value)}",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono),
                                color = CobaltPrimary,
                                modifier = Modifier.width(84.dp),
                            )
                            Slider(
                                value = value,
                                onValueChange = { next ->
                                    val snapped = (next * 20f).roundToInt() / 20f
                                    onSetParameter(name, snapped)
                                },
                                valueRange = -10f..10f,
                                colors = SliderDefaults.colors(
                                    thumbColor = CobaltPrimary,
                                    activeTrackColor = CobaltPrimary,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("graph_param_slider_$name"),
                            )
                        }
                    }
                }
            }
        }

        // Add Curve + 1-Tap Preset Gallery
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                onClick = { onAddEquation("") },
                shape = RoundedCornerShape(14.dp),
                color = CobaltPrimary,
                modifier = Modifier.testTag("graph_add_equation_button"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "Add f(x)",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                    )
                }
            }

            GraphQuickPresets.forEach { preset ->
                Surface(
                    onClick = { onApplyPreset(preset) },
                    shape = RoundedCornerShape(14.dp),
                    color = StudioSurfaceVariant,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier.testTag("graph_preset_${preset.label.lowercase().replace(" ", "_")}"),
                ) {
                    Text(
                        text = preset.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateInk,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
            }
        }
    }
}
