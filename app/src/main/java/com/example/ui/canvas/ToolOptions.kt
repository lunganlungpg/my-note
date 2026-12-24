package com.example.ui.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.calligraphy.CalligraphyFontRenderer
import com.example.model.AppSettings
import com.example.model.BuiltinCalligraphyFont
import com.example.model.CustomHandwritingFont
import com.example.model.DrawingTool
import com.example.model.EraserMode
import com.example.model.PageSpace
import com.example.model.Point
import com.example.render.InkGeometry
import com.example.render.InkPainter
import com.example.render.InkPalette
import com.example.ui.components.ChoiceRow
import com.example.ui.components.ColorDot
import com.example.ui.components.MenuRow
import com.example.ui.components.SwitchRow
import com.example.ui.components.ToolButton
import com.example.ui.components.currentLocale
import com.example.ui.theme.HighlighterColorSwatches
import com.example.ui.theme.PenColorSwatches
import com.example.ui.viewmodel.CanvasUiState
import kotlin.math.sin

class ToolOptionActions(
    val selectTool: (DrawingTool) -> Unit,
    val setColor: (Int) -> Unit,
    val addColor: (Int) -> Unit,
    val setWidth: (Float) -> Unit,
    val setEraserMode: (EraserMode) -> Unit,
    val setEraserSize: (Float) -> Unit,
    val setAutoText: (Boolean) -> Unit,
    val setFont: (String) -> Unit,
    val setTextFont: (String) -> Unit,
    val openFontStudio: () -> Unit,
    val selectAll: () -> Unit,
    val paste: () -> Unit,
    val clearPage: () -> Unit,
)

/** Settings of the active tool: colour, thickness and whatever else it has. */
@Composable
fun ColumnScope.ToolOptions(
    state: CanvasUiState,
    settings: AppSettings,
    fonts: List<CustomHandwritingFont>,
    palette: InkPalette,
    actions: ToolOptionActions,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 18.dp),
    ) {
        when (state.activeTool) {
            DrawingTool.PEN, DrawingTool.CALLIGRAPHY -> {
                ChoiceRow(
                    listOf(DrawingTool.PEN, DrawingTool.CALLIGRAPHY), state.activeTool,
                    { if (it == DrawingTool.PEN) "Pen" else "Calligraphy pen" }, actions.selectTool,
                    tag = { if (it == DrawingTool.PEN) "pen_type_plain" else "pen_type_calligraphy" },
                )
                Colors(PenColorSwatches + state.pen.customColors, state.inkColor, palette, actions)
                Thickness(state, palette, 1.5f..if (state.activeTool == DrawingTool.PEN) 24f else 40f, actions.setWidth)
                if (state.activeTool == DrawingTool.CALLIGRAPHY) {
                    SwitchRow(
                        "Turn my words into a font", settings.autoCalligraphyEnabled, actions.setAutoText,
                        detail = "Words are read by your AI and rewritten in the font below a moment after you stop.",
                    )
                    FontRow(settings.activeCalligraphyFontId, fonts, actions.setFont)
                    TextButton(actions.openFontStudio) { Text("Make a font from my handwriting") }
                }
            }
            DrawingTool.HIGHLIGHTER -> {
                Colors(HighlighterColorSwatches + state.pen.customColors.map { (it and 0x00FFFFFF) or 0x66000000 }, state.inkColor, palette, actions)
                Thickness(state, palette, 12f..80f, actions.setWidth)
            }
            DrawingTool.ERASER -> {
                ChoiceRow(EraserMode.entries, state.pen.eraserMode, { it.label }, actions.setEraserMode)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Size", style = MaterialTheme.typography.labelLarge)
                    Slider(state.pen.eraserSizeDp, actions.setEraserSize, valueRange = 4f..48f, modifier = Modifier.weight(1f).testTag("eraser_size"))
                }
                MenuRow(Icons.Filled.DeleteOutline, "Clear the whole page", actions.clearPage, Modifier.testTag("clear_page"), danger = true)
            }
            DrawingTool.LASSO -> {
                Text(
                    "Draw around something, or tap it, to move, resize, copy, recolour or solve it.",
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MenuRow(Icons.Filled.SelectAll, "Select everything", actions.selectAll)
                if (state.hasClipboard) MenuRow(Icons.Filled.ContentPaste, "Paste", actions.paste)
            }
            DrawingTool.TEXT -> {
                Text(
                    "Tap the page where you want to type. Tap existing text to change it.",
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Colors(PenColorSwatches + state.pen.customColors, state.pen.penColor, palette, actions)
                FontRow(settings.textFontId, fonts, actions.setTextFont)
            }
        }
    }
}

@Composable
private fun Colors(colors: List<Int>, selected: Int, palette: InkPalette, actions: ToolOptionActions) {
    var mixing by remember { mutableStateOf(false) }
    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        for (argb in colors.distinct()) {
            ColorDot(Color(palette.ink(argb or 0xFF000000.toInt())), colorName(argb), selected = argb == selected, onClick = { actions.setColor(argb) })
        }
        ToolButton(Icons.Filled.Palette, "Mix a colour", { mixing = !mixing }, Modifier.testTag("mix_color"), selected = mixing, size = 44.dp)
    }
    if (mixing) {
        ColorMixer(selected) { actions.addColor(it); mixing = false }
    }
}

/** Approximate spoken name, so colours can be told apart with a screen reader. */
private fun colorName(argb: Int): String {
    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(argb or 0xFF000000.toInt(), it) }
    if (hsv[1] < 0.35f || hsv[2] < 0.3f) return if (hsv[2] < 0.45f) "Black" else "Grey"
    return when (hsv[0]) {
        in 0f..15f, in 345f..360f -> "Red"
        in 15f..42f -> "Orange"
        in 42f..68f -> "Yellow"
        in 68f..165f -> "Green"
        in 165f..200f -> "Teal"
        in 200f..250f -> "Blue"
        in 250f..295f -> "Purple"
        else -> "Pink"
    }
}

@Composable
private fun ColorMixer(start: Int, onDone: (Int) -> Unit) {
    val initial = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(start or 0xFF000000.toInt(), it) } }
    var hue by remember { mutableFloatStateOf(initial[0]) }
    var saturation by remember { mutableFloatStateOf(initial[1].coerceAtLeast(0.4f)) }
    var brightness by remember { mutableFloatStateOf(initial[2].coerceAtLeast(0.4f)) }
    val color = Color.hsv(hue, saturation, brightness)
    Column(
        Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        MixerSlider("Colour", hue, 0f..360f, (0..6).map { Color.hsv(it * 60f, 1f, 1f) }) { hue = it }
        MixerSlider("Strength", saturation, 0f..1f, listOf(Color.hsv(hue, 0f, brightness), Color.hsv(hue, 1f, brightness))) { saturation = it }
        MixerSlider("Brightness", brightness, 0f..1f, listOf(Color.Black, Color.hsv(hue, saturation, 1f))) { brightness = it }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(color))
            Button({ onDone(color.toArgb()) }) { Text("Use this colour") }
        }
    }
}

@Composable
private fun MixerSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, track: List<Color>, onChange: (Float) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Box(contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(Brush.horizontalGradient(track)))
        Slider(
            value, onChange, valueRange = range,
            colors = androidx.compose.material3.SliderDefaults.colors(activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent),
        )
    }
}

@Composable
private fun Thickness(state: CanvasUiState, palette: InkPalette, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    val nib = state.activeTool == DrawingTool.CALLIGRAPHY
    val density = LocalDensity.current.density
    val color = palette.ink(state.inkColor)
    val width = state.inkWidth
    val painter = remember { InkPainter() }
    Canvas(Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(12.dp)).background(Color(palette.paper))) {
        // The same drawing code as the page, so this is exactly how the line will look
        val unit = density / PageSpace.REFERENCE_DENSITY
        val w = size.width / unit
        val h = size.height / unit
        val points = (0..60).map { i -> (i / 60f).let { t -> Point(w * (0.08f + 0.84f * t), h * (0.5f - 0.24f * sin(t * 6.28f)), 0L) } }
        scale(unit, unit, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            painter.draw(drawContext.canvas.nativeCanvas, InkGeometry.shape(points, width, nib), color, width)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Slider(width.coerceIn(range), onChange, valueRange = range, modifier = Modifier.weight(1f).testTag("ink_width"))
        Text(
            String.format(currentLocale(), "%.1f mm", width / PageSpace.REFERENCE_DENSITY * 0.15875f),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, modifier = Modifier.widthIn(min = 52.dp),
        )
    }
}

/** Handwriting fonts, each shown in its own letters. */
@Composable
fun FontRow(selected: String, custom: List<CustomHandwritingFont>, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val options = custom.map { it.fontId to it.name } + BuiltinCalligraphyFont.entries.map { it.id to it.displayName }
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((id, name) in options) FontSample(id, name, custom, id == selected) { onSelect(id) }
    }
}

@Composable
private fun FontSample(id: String, name: String, custom: List<CustomHandwritingFont>, selected: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val ink = MaterialTheme.colorScheme.onSurface.toArgb()
    androidx.compose.material3.Surface(
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.testTag("font_$id"),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(width = 84.dp, height = 34.dp)) {
                CalligraphyFontRenderer.drawStyledText(
                    drawContext.canvas.nativeCanvas, context, "Hello 42", 0f, size.height / 2f, 22.dp.toPx(), ink, id, custom,
                    maxWidthPx = size.width, autoShrinkMinScale = 0.6f,
                )
            }
            Text(name, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}
