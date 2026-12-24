package com.example.graphing

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.example.model.Point
import com.example.model.Stroke
import com.example.model.computeBounds
import com.example.render.InkPalette
import com.example.ui.components.PanelHeader
import com.example.ui.components.ToolButton
import com.example.ui.components.ToolIcons
import com.example.ui.components.currentLocale
import com.example.ui.maths.SymbolKeys
import com.example.ui.maths.typed
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalIsDark
import java.util.UUID
import kotlin.math.roundToInt

private val GRAPH_KEYS = listOf("x", "y", "=", "²", "^", "√(", "sin(", "cos(", "tan(", "ln(", "|", "π", "(", ")", "÷")

/** The graphing calculator, on the whole screen: the plot takes all the room the equations don't need. */
@Composable
fun GraphingCalculatorOverlay(
    uiState: GraphingUiState,
    controller: GraphController,
    hasPairedAi: Boolean,
    hasCanvasInk: Boolean,
    onPlotFromCanvasPage: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = uiState.isOpen,
        enter = fadeIn() + slideInVertically { it / 5 },
        exit = fadeOut() + slideOutVertically { it / 5 },
        modifier = modifier,
    ) {
        BackHandler(onBack = controller::close)
        BoxWithConstraints(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
                .pointerInput(Unit) { detectTapGestures { } }
                .testTag("graphing_calculator_overlay")
                .imePadding(),
        ) {
            // The curves use the whole screen; only buttons and text keep clear of the camera and the system's bars
            val edges = WindowInsets.safeDrawing.asPaddingValues()
            val direction = LocalLayoutDirection.current
            val left = edges.calculateLeftPadding(direction)
            val right = edges.calculateRightPadding(direction)
            val top = edges.calculateTopPadding()
            val bottom = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues().calculateBottomPadding()
            val beside = maxWidth >= 600.dp
            val paneWidth = if (maxWidth >= 900.dp) 380.dp else 310.dp
            // Measured without the keyboard, so typing leaves room for both
            val paneHeight = maxHeight * 0.52f
            val plot: @Composable (Modifier, PaddingValues) -> Unit = { plotModifier, clear ->
                GraphPlotCanvas(
                    clear = clear,
                    equations = uiState.equations,
                    selectedEquationId = uiState.selectedEquationId,
                    parameters = uiState.parameters,
                    viewport = uiState.viewport,
                    traceEnabled = uiState.traceEnabled,
                    showKeyPoints = uiState.showKeyPoints,
                    onViewportChange = controller::setViewport,
                    onStepZoom = controller::stepZoom,
                    onResetView = controller::resetViewport,
                    onToggleTrace = controller::toggleTrace,
                    onToggleKeyPoints = controller::toggleKeyPoints,
                    modifier = plotModifier,
                )
            }
            if (beside) {
                Row(Modifier.fillMaxSize()) {
                    plot(Modifier.weight(1f).fillMaxHeight(), PaddingValues(start = left, top = top, bottom = bottom))
                    EquationsPane(
                        uiState, controller, hasPairedAi, hasCanvasInk, onPlotFromCanvasPage, onOpenSettings,
                        Modifier.width(paneWidth + right).fillMaxHeight(), PaddingValues(top = top, end = right, bottom = bottom),
                    )
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    plot(Modifier.weight(1f).fillMaxWidth(), PaddingValues(start = left, top = top, end = right))
                    EquationsPane(
                        uiState, controller, hasPairedAi, hasCanvasInk, onPlotFromCanvasPage, onOpenSettings,
                        Modifier.fillMaxWidth().heightIn(max = paneHeight), PaddingValues(start = left, end = right, bottom = bottom),
                    )
                }
            }
        }
    }
}

@Composable
private fun EquationsPane(
    state: GraphingUiState,
    controller: GraphController,
    hasPairedAi: Boolean,
    hasCanvasInk: Boolean,
    onPlotFromCanvasPage: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier,
    clear: PaddingValues,
) {
    var writing by rememberSaveable { mutableStateOf(false) }
    Column(modifier.background(MaterialTheme.colorScheme.surface).padding(clear)) {
        PanelHeader("Graph", controller::close) {
            if (state.isRecognizingHandwriting) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            ToolButton(ToolIcons.Pen, "Write an equation", { if (hasPairedAi) writing = !writing else onOpenSettings() }, Modifier.testTag("graph_write"), selected = writing)
            ToolButton(Icons.Filled.Add, "Add an equation", { controller.add() }, Modifier.testTag("graph_add_equation"))
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp).padding(bottom = 14.dp),
        ) {
            state.statusMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (writing) WritingPad(controller)
            state.equations.forEachIndexed { index, entry -> EquationRow(entry, index, entry.id == state.selectedEquationId, controller) }
            for ((name, value) in state.parameters) ParameterSlider(name, value) { controller.setParameter(name, it) }
            if (hasCanvasInk && hasPairedAi) {
                TextButton(onPlotFromCanvasPage, Modifier.testTag("graph_import_page_button")) { Text("Read the equations on this page") }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Try", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                for (preset in GraphQuickPresets) TextButton({ controller.applyPreset(preset) }) { Text(preset.label) }
            }
        }
    }
}

@Composable
private fun EquationRow(entry: PlottedEquationEntry, index: Int, selected: Boolean, controller: GraphController) {
    val palette = if (LocalIsDark.current) InkPalette.DARK else InkPalette.LIGHT
    val color = Color(palette.ink(entry.colorArgb))
    var field by remember(entry.id) { mutableStateOf(TextFieldValue(entry.expressionText, TextRange(entry.expressionText.length))) }
    var sent by remember(entry.id) { mutableStateOf(entry.expressionText) }
    var focused by remember(entry.id) { mutableStateOf(false) }
    // Text changed from outside: a preset, or handwriting that was read
    LaunchedEffect(entry.expressionText) {
        if (entry.expressionText != sent) {
            sent = entry.expressionText
            field = TextFieldValue(sent, TextRange(sent.length))
        }
    }
    fun change(next: TextFieldValue) {
        field = next
        if (next.text != sent) {
            sent = next.text
            controller.setText(entry.id, next.text)
        }
    }
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
            .border(if (selected) 1.5.dp else 0.dp, if (selected) color else Color.Transparent, shape).testTag("graph_equation_row_$index"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { controller.cycleColor(entry.id) }
                    .semantics { contentDescription = "Change the colour of curve ${index + 1}" },
            ) { Box(Modifier.size(20.dp).clip(CircleShape).background(color.copy(alpha = if (entry.visible) 1f else 0.3f))) }
            BasicTextField(
                field, ::change, singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = JetBrainsMono, color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                modifier = Modifier.weight(1f).padding(vertical = 12.dp)
                    .onFocusChanged { focused = it.isFocused; if (it.isFocused) controller.select(entry.id) }
                    .testTag("graph_equation_input_$index"),
                decorationBox = { inner ->
                    if (field.text.isEmpty()) Text("y = x² − 2", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
                    inner()
                },
            )
            ToolButton(
                if (entry.visible) Icons.Filled.Visibility else Icons.Filled.VisibilityOff, if (entry.visible) "Hide this curve" else "Show this curve",
                { controller.toggleVisible(entry.id) }, size = 40.dp,
            )
            ToolButton(Icons.Filled.DeleteOutline, "Remove this equation", { controller.remove(entry.id) }, Modifier.testTag("graph_delete_equation_button_$index"), size = 40.dp)
        }
        if (entry.errorMessage != null && entry.expressionText.isNotBlank()) {
            Text(entry.errorMessage.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(start = 44.dp, end = 12.dp, bottom = 8.dp))
        }
        if (focused) SymbolKeys(GRAPH_KEYS, { change(field.typed(it)) }, Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp))
    }
}

@Composable
private fun ParameterSlider(name: String, value: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "$name = ${String.format(currentLocale(), "%.2f", value)}",
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono), modifier = Modifier.width(92.dp),
        )
        Slider(value, { onChange((it * 20f).roundToInt() / 20f) }, valueRange = -10f..10f, modifier = Modifier.weight(1f).testTag("graph_param_slider_$name"))
    }
}

/** A strip to write an equation on. It is read shortly after the pen stops. */
@Composable
private fun WritingPad(controller: GraphController) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    val current = remember { mutableStateListOf<Offset>() }
    val ink = MaterialTheme.colorScheme.onSurface
    fun toStrokes(): List<Stroke> = strokes.map { line ->
        val points = line.map { Point(it.x, it.y, 0L) }
        Stroke(id = UUID.randomUUID().toString(), points = points, color = 0xFF1E293B.toInt(), width = 7f, bounds = computeBounds(points))
    }
    Column {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth().height(132.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.background)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
        ) {
            if (strokes.isEmpty() && current.isEmpty()) {
                Text("Write an equation, for example y = x²", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Canvas(
                Modifier.fillMaxSize().testTag("graph_handwriting_pad").pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        current.clear()
                        current += down.position
                        drag(down.id) { change ->
                            change.historical.forEach { current += it.position }
                            current += change.position
                            change.consume()
                        }
                        strokes += current.toList()
                        current.clear()
                        controller.readSoon(toStrokes())
                    }
                },
            ) {
                strokes.forEach { drawInk(it, ink) }
                drawInk(current, ink)
            }
        }
        Row {
            TextButton({ controller.readNow(toStrokes()) }, enabled = strokes.isNotEmpty(), modifier = Modifier.testTag("graph_recognize_ink_button")) { Text("Read again") }
            TextButton({ strokes.clear() }, enabled = strokes.isNotEmpty()) { Text("Clear") }
        }
    }
}

private fun DrawScope.drawInk(points: List<Offset>, color: Color) {
    if (points.isEmpty()) return
    val width = 3.dp.toPx()
    if (points.size == 1) return drawCircle(color, width / 2, points[0])
    val path = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            quadraticTo(a.x, a.y, (a.x + b.x) / 2, (a.y + b.y) / 2)
        }
        lineTo(points.last().x, points.last().y)
    }
    drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
