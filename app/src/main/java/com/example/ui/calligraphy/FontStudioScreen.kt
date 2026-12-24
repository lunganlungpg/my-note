package com.example.ui.calligraphy

import android.graphics.PointF
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.calligraphy.CalligraphyFontRenderer
import com.example.model.CustomHandwritingFont
import com.example.ui.components.AppButton
import com.example.ui.components.AppDialog
import com.example.ui.components.AppField
import com.example.ui.components.AppIcons
import com.example.ui.components.AppSlider
import com.example.ui.components.BottomInsetSpacer
import com.example.ui.components.ButtonLook
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.EmptyState
import com.example.ui.components.Group
import com.example.ui.components.SCREEN_EDGE
import com.example.ui.components.ScreenScaffold
import com.example.ui.components.ToolButton
import com.example.ui.components.penUnderline
import com.example.ui.components.pressable
import com.example.ui.viewmodel.CanvasViewModel
import com.example.ui.viewmodel.FontDraft

private const val SAMPLE = "Hello 7 × 8 = 56"

/** Fonts made from the user's own handwriting, or loaded from a file. */
@Composable
fun FontStudioScreen(viewModel: CanvasViewModel, onBack: () -> Unit) {
    val draft = viewModel.fontDraft
    if (draft.isOpen) DrawFont(viewModel, draft) else FontList(viewModel, draft, onBack)
}

@Composable
private fun FontList(viewModel: CanvasViewModel, draft: FontDraft, onBack: () -> Unit) {
    val fonts by viewModel.customFonts.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<CustomHandwritingFont?>(null) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::importHandwritingFontFile) }
    BackHandler(onBack = onBack)
    ScreenScaffold("Handwriting fonts", "font_studio_screen", onBack) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = SCREEN_EDGE), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Draw your letters once, and typed text and answers appear in your own handwriting.", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppButton("Draw a font", { draft.start() }, Modifier.testTag("draw_new_font"), ButtonLook.MAIN, AppIcons.Edit)
                // Phones label font files in many ways, so any file may be picked and is checked afterwards
                AppButton("Load a font file", { runCatching { import.launch(arrayOf("*/*")) } }, look = ButtonLook.PAPER, icon = AppIcons.Load)
            }
            if (fonts.isEmpty()) EmptyState("Your letters go here", "Drawing them takes about five minutes. You can stop in between and add the rest later.")
            Group(lineInset = 16.dp) {
                for (font in fonts) row {
                    val active = settings.activeCalligraphyFontId == font.fontId
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.testTag("saved_font").selectable(active, remember { MutableInteractionSource() }, ripple(), role = Role.RadioButton) { viewModel.selectFont(font.fontId) }
                            .padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(font.name, style = MaterialTheme.typography.titleMedium)
                                if (active) Icon(AppIcons.Check, contentDescription = "In use", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            }
                            Preview(font, SAMPLE)
                        }
                        if (!font.isImportedTtf) ToolButton(AppIcons.Edit, "Change ${font.name}", { draft.start(font) }, iconSize = 22.dp)
                        ToolButton(AppIcons.Delete, "Delete ${font.name}", { deleting = font }, tint = MaterialTheme.colorScheme.error, iconSize = 22.dp)
                    }
                }
            }
            BottomInsetSpacer()
        }
    }
    deleting?.let { font ->
        ConfirmDialog(
            "Delete “${font.name}”?", "Text written with it changes to another font.", "Delete",
            { deleting = null; viewModel.deleteCustomHandwritingFont(font.fontId) }, { deleting = null },
        )
    }
}

@Composable
private fun Preview(font: CustomHandwritingFont, text: String) {
    val context = LocalContext.current
    val ink = MaterialTheme.colorScheme.onSurface.toArgb()
    Canvas(Modifier.fillMaxWidth().height(44.dp)) {
        CalligraphyFontRenderer.drawStyledText(
            drawContext.canvas.nativeCanvas, context, text, 0f, size.height / 2f, 28.dp.toPx(), ink, font.fontId, listOf(font),
            maxWidthPx = size.width, autoShrinkMinScale = 0.6f,
        )
    }
}

@Composable
private fun DrawFont(viewModel: CanvasViewModel, draft: FontDraft) {
    var leaving by remember { mutableStateOf(false) }
    fun save() {
        viewModel.saveDrawnHandwritingFont(draft.fontId, draft.name.trim().ifEmpty { FontDraft.DEFAULT_NAME }, draft.glyphs.toMap(), draft.weight)
        draft.close()
    }
    fun leave() = if (draft.hasChanges && draft.glyphs.isNotEmpty()) leaving = true else draft.close()
    BackHandler(onBack = ::leave)
    ScreenScaffold(
        "Draw your letters", "font_draw_screen", ::leave,
        actions = { AppButton("Save", ::save, Modifier.padding(end = 10.dp).testTag("save_font"), ButtonLook.MAIN, enabled = draft.glyphs.isNotEmpty(), small = true) },
    ) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = SCREEN_EDGE), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LetterRow(draft)
            LetterPad(draft)
            val sample = remember(draft.glyphs.toMap(), draft.weight) { CustomHandwritingFont(id = "draft", name = draft.name, glyphs = draft.glyphs.toMap(), strokeWeightScale = draft.weight) }
            Preview(sample, SAMPLE)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Thickness", style = MaterialTheme.typography.titleMedium)
                AppSlider(draft.weight, { draft.weight = it }, 0.6f..1.8f, "Thickness", Modifier.weight(1f))
            }
            AppField(draft.name, { draft.name = it }, Modifier.fillMaxWidth().testTag("font_name"), label = "Name", container = MaterialTheme.colorScheme.surface)
            Text("Letters you leave out use another font until you draw them.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            BottomInsetSpacer()
            Spacer(Modifier.height(12.dp))
        }
    }
    if (leaving) {
        AppDialog(
            "Save your letters?", { leaving = false },
            confirm = { AppButton("Save", { leaving = false; save() }, look = ButtonLook.MAIN) },
            dismiss = { AppButton("Discard", { leaving = false; draft.close() }, look = ButtonLook.DANGER) },
        ) { Text("You have drawn ${draft.glyphs.size} of ${FontDraft.LETTERS.size}. You can add the rest later.", style = MaterialTheme.typography.bodyLarge) }
    }
}

/** All letters: the drawn ones in ink, the missing ones in pencil, the current one underlined. */
@Composable
private fun LetterRow(draft: FontDraft) {
    val list = rememberLazyListState()
    LaunchedEffect(draft.letter) { list.animateScrollToItem((FontDraft.LETTERS.indexOf(draft.letter) - 2).coerceAtLeast(0)) }
    val colors = MaterialTheme.colorScheme
    LazyRow(state = list, modifier = Modifier.testTag("letters")) {
        items(FontDraft.LETTERS) { letter ->
            val current = letter == draft.letter
            val done = letter in draft.glyphs
            val source = remember { MutableInteractionSource() }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(46.dp).selectable(current, source, indication = null, role = Role.Tab) { draft.letter = letter }.pressable(source, 0.88f),
            ) {
                Text(letter, style = MaterialTheme.typography.headlineSmall, color = if (current || done) colors.onBackground else colors.outline, modifier = Modifier.penUnderline(current).padding(horizontal = 3.dp, vertical = 5.dp))
            }
        }
    }
}

/** Where one letter is drawn. The lines show how tall capitals and small letters should be. */
@Composable
private fun LetterPad(draft: FontDraft) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val strokes = remember { mutableStateListOf<List<PointF>>() }
    val live = remember { mutableStateListOf<PointF>() }
    val colors = MaterialTheme.colorScheme
    val height = size.height.toFloat()

    // Show what was drawn for this letter before, in the middle of the pad
    LaunchedEffect(draft.letter, size) {
        strokes.clear()
        val saved = draft.glyphs[draft.letter].orEmpty()
        if (saved.isEmpty() || height <= 0f) return@LaunchedEffect
        val unit = CalligraphyFontRenderer.glyphUnitWidth(height)
        val xs = saved.flatMap { stroke -> stroke.map { it.x } }
        val shift = size.width / 2f - (xs.min() + xs.max()) / 2f * unit
        strokes += saved.map { stroke -> stroke.map { PointF(it.x * unit + shift, it.y * height) } }
    }
    fun keep() {
        if (strokes.isEmpty()) draft.glyphs.remove(draft.letter)
        else draft.glyphs[draft.letter] = CalligraphyFontRenderer.normalizeGlyphStrokes(strokes.toList(), height)
    }

    val shape = RoundedCornerShape(18.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxWidth().height(230.dp).clip(shape).background(colors.surface).border(0.8.dp, colors.outlineVariant, shape).onSizeChanged { size = it },
    ) {
        if (strokes.isEmpty() && live.isEmpty()) {
            Text(draft.letter, style = MaterialTheme.typography.displayLarge, color = colors.onSurface.copy(alpha = 0.12f))
        }
        Canvas(
            Modifier.fillMaxSize().testTag("letter_pad").pointerInput(draft.letter) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    live.clear()
                    live += PointF(down.position.x, down.position.y)
                    drag(down.id) { change ->
                        change.historical.forEach { live += PointF(it.position.x, it.position.y) }
                        live += PointF(change.position.x, change.position.y)
                        change.consume()
                    }
                    strokes += live.toList()
                    live.clear()
                    keep()
                }
            },
        ) {
            val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
            fun rule(share: Float, effect: PathEffect?) =
                drawLine(colors.outlineVariant, Offset(0f, this.size.height * share), Offset(this.size.width, this.size.height * share), 1.5.dp.toPx(), pathEffect = effect)
            rule(0.14f, dash)
            rule(0.42f, dash)
            rule(CalligraphyFontRenderer.GLYPH_BASELINE, null)
            // As thick as it will be in text
            val width = this.size.height / 0.92f * 0.068f * draft.weight
            strokes.forEach { drawLetterStroke(it, colors.onSurface, width) }
            drawLetterStroke(live, colors.onSurface, width)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("${draft.glyphs.size} of ${FontDraft.LETTERS.size} drawn", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f).padding(start = 4.dp))
        ToolButton(AppIcons.Undo, "Undo", { strokes.removeLastOrNull(); keep() }, enabled = strokes.isNotEmpty())
        ToolButton(AppIcons.Delete, "Clear", { strokes.clear(); keep() }, Modifier.padding(end = 6.dp), enabled = strokes.isNotEmpty())
        AppButton("Next", draft::nextLetter, Modifier.testTag("next_letter"), ButtonLook.MAIN)
    }
}

private fun DrawScope.drawLetterStroke(points: List<PointF>, color: Color, width: Float) {
    if (points.isEmpty()) return
    if (points.size == 1) return drawCircle(color, width / 2, Offset(points[0].x, points[0].y))
    val path = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            quadraticTo(a.x, a.y, (a.x + b.x) / 2, (a.y + b.y) / 2)
        }
        lineTo(points.last().x, points.last().y)
    }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
