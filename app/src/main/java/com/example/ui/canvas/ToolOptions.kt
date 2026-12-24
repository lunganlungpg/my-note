package com.example.ui.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.calligraphy.CalligraphyFontRenderer
import com.example.model.AppSettings
import com.example.model.BuiltinCalligraphyFont
import com.example.model.CustomHandwritingFont
import com.example.model.DrawingTool
import com.example.model.EraserMode
import com.example.model.PageSpace
import com.example.render.InkPalette
import com.example.ui.components.AppButton
import com.example.ui.components.AppIcons
import com.example.ui.components.AppSlider
import com.example.ui.components.ButtonLook
import com.example.ui.components.ChoiceRow
import com.example.ui.components.ColorDot
import com.example.ui.components.MenuRow
import com.example.ui.components.Segmented
import com.example.ui.components.SwitchRow
import com.example.ui.components.ToolButton
import com.example.ui.components.penUnderline
import com.example.ui.components.pressable
import com.example.ui.theme.HighlighterColorSwatches
import com.example.ui.theme.PenColorSwatches
import com.example.ui.viewmodel.CanvasUiState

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
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 18.dp),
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
                        detail = "Words are read by your AI and rewritten in the font below a moment after you stop.", inset = 0.dp,
                    )
                    FontRow(settings.activeCalligraphyFontId, fonts, actions.setFont)
                    AppButton("Make a font from my handwriting", actions.openFontStudio, icon = AppIcons.Fonts, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            }
            DrawingTool.HIGHLIGHTER -> {
                Colors(HighlighterColorSwatches + state.pen.customColors.map { (it and 0x00FFFFFF) or 0x66000000 }, state.inkColor, palette, actions)
                Thickness(state, palette, 12f..80f, actions.setWidth)
            }
            DrawingTool.ERASER -> {
                Segmented(EraserMode.entries, state.pen.eraserMode, { it.label }, actions.setEraserMode, Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Size", style = MaterialTheme.typography.titleMedium)
                    AppSlider(state.pen.eraserSizeDp, actions.setEraserSize, 4f..48f, "Eraser size", Modifier.weight(1f).testTag("eraser_size"))
                }
                AppButton("Clear the whole page", actions.clearPage, Modifier.fillMaxWidth().testTag("clear_page"), ButtonLook.DANGER, AppIcons.Delete)
            }
            DrawingTool.LASSO -> {
                Remark("Draw around something, or tap it, to move, resize, copy, recolour or solve it.")
                MenuRow(AppIcons.SelectAll, "Select everything", actions.selectAll, inset = 0.dp)
                if (state.hasClipboard) MenuRow(AppIcons.Paste, "Paste", actions.paste, inset = 0.dp)
            }
            DrawingTool.TEXT -> {
                Remark("Tap the page where you want to type. Tap existing text to change it.")
                Colors(PenColorSwatches + state.pen.customColors, state.pen.penColor, palette, actions)
                FontRow(settings.textFontId, fonts, actions.setTextFont)
            }
        }
    }
}

@Composable
private fun Remark(text: String) =
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))

@Composable
private fun Colors(colors: List<Int>, selected: Int, palette: InkPalette, actions: ToolOptionActions) {
    var mixing by remember { mutableStateOf(false) }
    BoxWithConstraints {
        // On a small phone the usual colours and the palette still fit side by side
        val dot = ((maxWidth + 8.dp) / (PenColorSwatches.size + 1)).coerceIn(38.dp, 46.dp)
        // The first dot lines up with the text above it
        Row(Modifier.offset(x = (-4).dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            for (argb in colors.distinct()) {
                ColorDot(Color(palette.ink(argb or 0xFF000000.toInt())), colorName(argb), selected = argb == selected, onClick = { actions.setColor(argb) }, size = dot)
            }
            ToolButton(AppIcons.Palette, "Mix a colour", { mixing = !mixing }, Modifier.testTag("mix_color"), selected = mixing, size = dot)
        }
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
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        MixerSlider("Colour", hue, 0f..360f, (0..6).map { Color.hsv(it * 60f, 1f, 1f) }) { hue = it }
        MixerSlider("Strength", saturation, 0f..1f, listOf(Color.hsv(hue, 0f, brightness), Color.hsv(hue, 1f, brightness))) { saturation = it }
        MixerSlider("Brightness", brightness, 0f..1f, listOf(Color.Black, Color.hsv(hue, saturation, 1f))) { brightness = it }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 10.dp)) {
            Box(Modifier.size(42.dp).background(color, CircleShape))
            AppButton("Use this colour", { onDone(color.toArgb()) }, Modifier.weight(1f), ButtonLook.MAIN)
        }
    }
}

@Composable
private fun MixerSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, track: List<Color>, onChange: (Float) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    AppSlider(value, onChange, range, label, track = Brush.horizontalGradient(track))
}

/** From a hairline to a felt tip. The handle shows the line in its real thickness and colour. */
@Composable
private fun Thickness(state: CanvasUiState, palette: InkPalette, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    val color = Color(palette.ink(state.inkColor or 0xFF000000.toInt()))
    val dot = (state.inkWidth / PageSpace.REFERENCE_DENSITY).dp
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val ends = MaterialTheme.colorScheme.onSurfaceVariant
        Box(Modifier.size(4.dp).background(ends, CircleShape))
        AppSlider(state.inkWidth, onChange, range, "Thickness", Modifier.weight(1f).testTag("ink_width"), mark = { Box(Modifier.size(dot.coerceIn(1.dp, 24.dp)).background(color, CircleShape)) })
        Box(Modifier.size(13.dp).background(ends, CircleShape))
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
    val source = remember { MutableInteractionSource() }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .testTag("font_$id")
            .pressable(source, 0.96f)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .selectable(selected, source, indication = null, role = Role.RadioButton, onClick = onClick)
            .width(112.dp).heightIn(min = 68.dp).padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Canvas(Modifier.size(width = 88.dp, height = 34.dp)) {
            CalligraphyFontRenderer.drawStyledText(
                drawContext.canvas.nativeCanvas, context, "Hello 42", 0f, size.height / 2f, 22.dp.toPx(), ink, id, custom,
                maxWidthPx = size.width, autoShrinkMinScale = 0.6f,
            )
        }
        Text(name, style = MaterialTheme.typography.labelMedium, maxLines = 1, modifier = Modifier.penUnderline(selected).padding(bottom = 4.dp))
    }
}
