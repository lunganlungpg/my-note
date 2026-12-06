package com.example.ui.calligraphy

import android.graphics.PointF
import android.view.MotionEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke as ComposeStroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.calligraphy.CalligraphyFontRenderer
import com.example.model.CustomHandwritingFont
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltOnContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.SlateInk
import com.example.ui.theme.SlateInkMuted
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioGridLine
import com.example.ui.theme.StudioPaper
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceVariant
import com.example.ui.theme.TargetRed
import kotlin.math.hypot

private enum class StudioTab(val label: String) {
    DRAW_FONT("Draw My Hand"),
    MY_FONTS("Saved & Import"),
}

private enum class GlyphGroup(val label: String, val chars: List<String>) {
    QUICK("Starter", listOf("A", "E", "H", "L", "O", "a", "e", "o", "1", "2", "3", "x")),
    UPPER("A–Z", ('A'..'Z').map { it.toString() }),
    LOWER("a–z", ('a'..'z').map { it.toString() }),
    NUMBERS("0–9 +", listOf("0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "+", "-", "=", "π")),
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun HandwritingFontStudioDialog(
    customFonts: List<CustomHandwritingFont>,
    activeFontId: String,
    onDismiss: () -> Unit,
    onSaveDrawnFont: (existingId: String?, name: String, glyphs: Map<String, List<List<PointF>>>, weightScale: Float) -> Unit,
    onRequestImportFontFile: () -> Unit,
    onSelectFont: (String) -> Unit,
    onDeleteFont: (String) -> Unit,
) {
    val context = LocalContext.current
    var activeTab by remember { mutableStateOf(StudioTab.DRAW_FONT) }
    var editingFontId by remember { mutableStateOf<String?>(null) }
    var fontName by remember { mutableStateOf("My Handwriting") }
    var weightScale by remember { mutableFloatStateOf(1.0f) }
    var selectedGroup by remember { mutableStateOf(GlyphGroup.QUICK) }
    var selectedChar by remember { mutableStateOf("A") }
    var previewText by remember { mutableStateOf("Hello 123") }

    val glyphsMap = remember { mutableStateMapOf<String, List<List<PointF>>>() }
    val activeGlyphRawStrokes = remember { mutableStateListOf<List<PointF>>() }
    val liveStrokePts = remember { mutableStateListOf<PointF>() }
    var padSize by remember { mutableStateOf(IntSize(400, 400)) }
    var drawTick by remember { mutableIntStateOf(0) }

    fun loadGlyphIntoPad(ch: String) {
        activeGlyphRawStrokes.clear()
        liveStrokePts.clear()
        val existing = glyphsMap[ch]
        if (existing != null && padSize.width > 10 && padSize.height > 10) {
            existing.forEach { normStroke ->
                activeGlyphRawStrokes.add(
                    normStroke.map { pt -> PointF(pt.x * padSize.width, pt.y * padSize.height) },
                )
            }
        }
        drawTick++
    }

    fun commitPadToGlyph(ch: String) {
        if (activeGlyphRawStrokes.isEmpty()) {
            glyphsMap.remove(ch)
        } else {
            val normalized = CalligraphyFontRenderer.normalizeGlyphStrokes(
                rawStrokes = activeGlyphRawStrokes.toList(),
                padWidth = padSize.width.toFloat(),
                padHeight = padSize.height.toFloat(),
            )
            if (normalized.isNotEmpty()) {
                glyphsMap[ch] = normalized
            }
        }
    }

    fun startEditingExistingFont(font: CustomHandwritingFont) {
        editingFontId = font.id
        fontName = font.name
        weightScale = font.strokeWeightScale
        glyphsMap.clear()
        glyphsMap.putAll(font.glyphs)
        selectedChar = font.glyphs.keys.firstOrNull() ?: "A"
        loadGlyphIntoPad(selectedChar)
        activeTab = StudioTab.DRAW_FONT
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = StudioSurface,
            border = BorderStroke(1.dp, StudioBorder),
            shadowElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .padding(vertical = 18.dp)
                .testTag("handwriting_font_studio_dialog"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.font_studio_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = SlateInk,
                        )
                        Text(
                            text = stringResource(R.string.font_studio_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateInkMuted,
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(44.dp)) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.cd_close_dialog),
                            tint = SlateInkMuted,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Mode Tabs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StudioTab.entries.forEach { tab ->
                        FilterChip(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            label = { Text(tab.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CobaltContainer,
                                selectedLabelColor = CobaltOnContainer,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("font_studio_tab_${tab.name.lowercase()}"),
                        )
                    }
                }

                HorizontalDivider(color = StudioBorder, modifier = Modifier.padding(vertical = 8.dp))

                if (activeTab == StudioTab.DRAW_FONT) {
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = fontName,
                            onValueChange = { fontName = it },
                            label = { Text(stringResource(R.string.font_studio_name_label)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("font_studio_name_input"),
                        )

                        // Group selector chips
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            GlyphGroup.entries.forEach { group ->
                                FilterChip(
                                    selected = selectedGroup == group,
                                    onClick = {
                                        commitPadToGlyph(selectedChar)
                                        selectedGroup = group
                                        selectedChar = group.chars.first()
                                        loadGlyphIntoPad(selectedChar)
                                    },
                                    label = { Text(group.label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = CobaltContainer,
                                        selectedLabelColor = CobaltOnContainer,
                                    ),
                                )
                            }
                        }

                        // Character selector ribbon
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            selectedGroup.chars.forEach { ch ->
                                val isCurrent = ch == selectedChar
                                val isDrawn = glyphsMap.containsKey(ch)
                                Surface(
                                    onClick = {
                                        commitPadToGlyph(selectedChar)
                                        selectedChar = ch
                                        loadGlyphIntoPad(ch)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isCurrent) CobaltPrimary else StudioSurfaceVariant,
                                    border = BorderStroke(
                                        width = if (isDrawn && !isCurrent) 1.5.dp else 1.dp,
                                        color = when {
                                            isCurrent -> CobaltPrimary
                                            isDrawn -> EmeraldSuccess
                                            else -> StudioBorder
                                        },
                                    ),
                                    modifier = Modifier.size(42.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = ch,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (isCurrent) Color.White else SlateInk,
                                        )
                                        if (isDrawn) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(4.dp)
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isCurrent) Color.White else EmeraldSuccess),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Interactive Glyph Drawing Pad
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(190.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(StudioPaper)
                                .border(1.5.dp, CobaltPrimary.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                                .onSizeChanged { newSize ->
                                    if (newSize != padSize && newSize.width > 0 && newSize.height > 0) {
                                        padSize = newSize
                                        loadGlyphIntoPad(selectedChar)
                                    }
                                }
                                .pointerInteropFilter { event ->
                                    val x = event.x.coerceIn(0f, padSize.width.toFloat())
                                    val y = event.y.coerceIn(0f, padSize.height.toFloat())
                                    when (event.actionMasked) {
                                        MotionEvent.ACTION_DOWN -> {
                                            liveStrokePts.clear()
                                            liveStrokePts.add(PointF(x, y))
                                            drawTick++
                                        }
                                        MotionEvent.ACTION_MOVE -> {
                                            val prev = liveStrokePts.lastOrNull()
                                            if (prev == null || hypot(x - prev.x, y - prev.y) >= 2f) {
                                                liveStrokePts.add(PointF(x, y))
                                                drawTick++
                                            }
                                        }
                                        MotionEvent.ACTION_UP -> {
                                            if (liveStrokePts.isNotEmpty()) {
                                                activeGlyphRawStrokes.add(liveStrokePts.toList())
                                                liveStrokePts.clear()
                                                commitPadToGlyph(selectedChar)
                                                drawTick++
                                            }
                                        }
                                        MotionEvent.ACTION_CANCEL -> {
                                            liveStrokePts.clear()
                                            drawTick++
                                        }
                                    }
                                    true
                                }
                                .testTag("font_studio_draw_pad"),
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                @Suppress("UNUSED_VARIABLE")
                                val tick = drawTick

                                // Writing guide lines (ascender, x-height, baseline)
                                val topGuide = size.height * 0.22f
                                val midGuide = size.height * 0.5f
                                val baseGuide = size.height * 0.78f
                                val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                                drawLine(StudioGridLine, Offset(0f, topGuide), Offset(size.width, topGuide), 1.2f, pathEffect = dash)
                                drawLine(StudioGridLine, Offset(0f, midGuide), Offset(size.width, midGuide), 1.2f, pathEffect = dash)
                                drawLine(CobaltPrimary.copy(alpha = 0.25f), Offset(0f, baseGuide), Offset(size.width, baseGuide), 1.6f)

                                val strokeW = (10f * weightScale).coerceIn(5f, 20f)
                                fun drawStrokePts(pts: List<PointF>) {
                                    if (pts.isEmpty()) return
                                    if (pts.size == 1) {
                                        drawCircle(SlateInk, radius = strokeW / 2f, center = Offset(pts[0].x, pts[0].y))
                                        return
                                    }
                                    val path = Path().apply {
                                        moveTo(pts[0].x, pts[0].y)
                                        for (i in 1 until pts.size) {
                                            val p = pts[i - 1]
                                            val c = pts[i]
                                            quadraticTo(p.x, p.y, (p.x + c.x) / 2f, (p.y + c.y) / 2f)
                                        }
                                        lineTo(pts.last().x, pts.last().y)
                                    }
                                    drawPath(
                                        path = path,
                                        color = SlateInk,
                                        style = ComposeStroke(
                                            width = strokeW,
                                            cap = StrokeCap.Round,
                                            join = StrokeJoin.Round,
                                        ),
                                    )
                                }
                                activeGlyphRawStrokes.forEach { drawStrokePts(it) }
                                if (liveStrokePts.isNotEmpty()) drawStrokePts(liveStrokePts)
                            }

                            // Ghost watermark of target character
                            Text(
                                text = selectedChar,
                                style = MaterialTheme.typography.displayLarge,
                                color = SlateInk.copy(alpha = 0.08f),
                                modifier = Modifier.align(Alignment.Center),
                            )

                            // Pad toolbar controls
                            Row(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Surface(
                                    onClick = {
                                        activeGlyphRawStrokes.clear()
                                        liveStrokePts.clear()
                                        glyphsMap.remove(selectedChar)
                                        drawTick++
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = StudioSurface.copy(alpha = 0.9f),
                                    border = BorderStroke(1.dp, StudioBorder),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Icon(Icons.Filled.Refresh, contentDescription = null, tint = SlateInkMuted, modifier = Modifier.size(14.dp))
                                        Text("Clear", style = MaterialTheme.typography.labelSmall, color = SlateInkMuted)
                                    }
                                }
                                Surface(
                                    onClick = {
                                        commitPadToGlyph(selectedChar)
                                        val idx = selectedGroup.chars.indexOf(selectedChar)
                                        val nextIdx = (idx + 1) % selectedGroup.chars.size
                                        selectedChar = selectedGroup.chars[nextIdx]
                                        loadGlyphIntoPad(selectedChar)
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = CobaltContainer,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Text("Next", style = MaterialTheme.typography.labelSmall, color = CobaltOnContainer)
                                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = CobaltPrimary, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }

                        // Stroke thickness slider
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Ink Weight",
                                style = MaterialTheme.typography.labelMedium,
                                color = SlateInkMuted,
                            )
                            Slider(
                                value = weightScale,
                                onValueChange = { weightScale = it },
                                valueRange = 0.65f..1.75f,
                                colors = SliderDefaults.colors(
                                    thumbColor = CobaltPrimary,
                                    activeTrackColor = CobaltPrimary,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(26.dp),
                            )
                            Text(
                                text = "${glyphsMap.size} drawn",
                                style = MaterialTheme.typography.labelSmall,
                                color = CobaltPrimary,
                            )
                        }

                        // Live Handwritten Font Preview Banner
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = StudioSurfaceVariant,
                            border = BorderStroke(1.dp, StudioBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "Live Preview (${fontName.ifBlank { "My Handwriting" }})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateInkMuted,
                                )
                                val draftFont = CustomHandwritingFont(
                                    id = "preview",
                                    name = fontName,
                                    isImportedTtf = false,
                                    glyphs = glyphsMap.toMap(),
                                    strokeWeightScale = weightScale,
                                )
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(54.dp),
                                ) {
                                    @Suppress("UNUSED_VARIABLE")
                                    val tick = drawTick
                                    CalligraphyFontRenderer.drawStyledText(
                                        canvas = drawContext.canvas.nativeCanvas,
                                        context = context,
                                        text = previewText.ifBlank { "Hello 123" },
                                        anchorX = 12f,
                                        anchorY = size.height / 2f,
                                        fontSizePx = 42f,
                                        colorArgb = 0xFF1A1D23.toInt(),
                                        fontId = draftFont.fontId,
                                        customFonts = listOf(draftFont),
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = onRequestImportFontFile) {
                            Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Import .ttf")
                        }
                        Row {
                            TextButton(onClick = onDismiss) {
                                Text(stringResource(R.string.action_cancel))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Button(
                                onClick = {
                                    commitPadToGlyph(selectedChar)
                                    if (glyphsMap.isNotEmpty()) {
                                        onSaveDrawnFont(editingFontId, fontName, glyphsMap.toMap(), weightScale)
                                        onDismiss()
                                    }
                                },
                                enabled = glyphsMap.isNotEmpty(),
                                colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                                modifier = Modifier.testTag("save_handwriting_font_button"),
                            ) {
                                Text(stringResource(R.string.action_save))
                            }
                        }
                    }
                } else {
                    // Tab 2: Import .ttf/.otf + Manage Saved Fonts
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onRequestImportFontFile,
                            border = BorderStroke(1.2.dp, CobaltPrimary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("import_ttf_font_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.UploadFile,
                                contentDescription = null,
                                tint = CobaltPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.action_import_ttf_font),
                                color = CobaltPrimary,
                            )
                        }

                        if (customFonts.isEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = StudioSurfaceVariant,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = stringResource(R.string.font_studio_empty_saved),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateInkMuted,
                                    modifier = Modifier.padding(14.dp),
                                )
                            }
                        } else {
                            customFonts.forEach { font ->
                                val isActive = activeFontId == font.fontId
                                Surface(
                                    onClick = { onSelectFont(font.fontId) },
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (isActive) CobaltContainer.copy(alpha = 0.6f) else StudioSurfaceVariant,
                                    border = BorderStroke(
                                        width = if (isActive) 1.5.dp else 1.dp,
                                        color = if (isActive) CobaltPrimary else StudioBorder,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = font.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = SlateInk,
                                            )
                                            Text(
                                                text = if (font.isImportedTtf) {
                                                    "Imported .ttf/.otf font"
                                                } else {
                                                    "Drawn handwriting · ${font.glyphs.size} glyphs"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SlateInkMuted,
                                            )
                                        }
                                        if (isActive) {
                                            Icon(
                                                imageVector = Icons.Filled.Check,
                                                contentDescription = "Active font",
                                                tint = CobaltPrimary,
                                                modifier = Modifier
                                                    .padding(end = 4.dp)
                                                    .size(18.dp),
                                            )
                                        }
                                        if (!font.isImportedTtf) {
                                            IconButton(
                                                onClick = { startEditingExistingFont(font) },
                                                modifier = Modifier.size(40.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Edit,
                                                    contentDescription = "Edit handwriting font",
                                                    tint = SlateInk,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { onDeleteFont(font.fontId) },
                                            modifier = Modifier.size(40.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.DeleteOutline,
                                                contentDescription = "Delete font",
                                                tint = TargetRed,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Button(
                            onClick = onDismiss,
                            colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                        ) {
                            Text(stringResource(R.string.action_done))
                        }
                    }
                }
            }
        }
    }
}
