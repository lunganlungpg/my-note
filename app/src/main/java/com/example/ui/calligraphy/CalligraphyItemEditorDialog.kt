package com.example.ui.calligraphy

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.calligraphy.CalligraphyFontRenderer
import com.example.model.BuiltinCalligraphyFont
import com.example.model.CalligraphyItem
import com.example.model.CustomHandwritingFont
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltOnContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.PenColorSwatches
import com.example.ui.theme.SlateInk
import com.example.ui.theme.SlateInkMuted
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceVariant
import com.example.ui.theme.TargetRed

@Composable
fun CalligraphyItemEditorDialog(
    item: CalligraphyItem,
    customFonts: List<CustomHandwritingFont>,
    onDismiss: () -> Unit,
    onSave: (text: String, fontId: String, colorArgb: Int, fontSizePx: Float) -> Unit,
    onDelete: () -> Unit,
) {
    var draftText by remember(item) { mutableStateOf(item.text) }
    var selectedFontId by remember(item) { mutableStateOf(item.fontId) }
    var selectedColor by remember(item) { mutableIntStateOf(item.colorArgb) }
    var fontSizePx by remember(item) { mutableFloatStateOf(item.fontSizePx) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = StudioSurface,
            border = BorderStroke(1.dp, StudioBorder),
            shadowElevation = 10.dp,
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .testTag("calligraphy_item_editor_dialog"),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.title_edit_calligraphy),
                    style = MaterialTheme.typography.titleLarge,
                    color = SlateInk,
                )

                OutlinedTextField(
                    value = draftText,
                    onValueChange = { draftText = it },
                    label = { Text("Text") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                // Font Switcher Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    customFonts.forEach { custom ->
                        val active = selectedFontId == custom.fontId
                        Surface(
                            onClick = { selectedFontId = custom.fontId },
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) CobaltContainer else StudioSurfaceVariant,
                            border = BorderStroke(if (active) 1.5.dp else 1.dp, if (active) CobaltPrimary else StudioBorder),
                        ) {
                            Text(
                                text = custom.name,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (active) CobaltOnContainer else SlateInk,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }

                    BuiltinCalligraphyFont.entries.forEach { font ->
                        val active = selectedFontId == font.id
                        val family = remember(font) { FontFamily(Font(CalligraphyFontRenderer.fontResFor(font))) }
                        Surface(
                            onClick = { selectedFontId = font.id },
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) CobaltContainer else StudioSurfaceVariant,
                            border = BorderStroke(if (active) 1.5.dp else 1.dp, if (active) CobaltPrimary else StudioBorder),
                        ) {
                            Text(
                                text = font.displayName,
                                fontFamily = family,
                                fontSize = 19.sp,
                                color = if (active) CobaltOnContainer else SlateInk,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                // Ink Color Swatches
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    PenColorSwatches.forEach { swatch ->
                        val active = swatch.toArgb() == selectedColor
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .border(if (active) 2.5.dp else 1.dp, if (active) CobaltPrimary else StudioBorder, CircleShape)
                                .padding(4.dp)
                                .clip(CircleShape)
                                .background(swatch)
                                .clickable { selectedColor = swatch.toArgb() },
                        )
                    }
                }

                // Size Slider
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Size", style = MaterialTheme.typography.labelMedium, color = SlateInkMuted)
                    Slider(
                        value = fontSizePx,
                        onValueChange = { fontSizePx = it },
                        valueRange = 36f..160f,
                        colors = SliderDefaults.colors(
                            thumbColor = CobaltPrimary,
                            activeTrackColor = CobaltPrimary,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(26.dp),
                    )
                    Text("${fontSizePx.toInt()}", style = MaterialTheme.typography.labelSmall, color = SlateInkMuted)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDelete) {
                        androidx.compose.material3.Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = null,
                            tint = TargetRed,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.action_delete), color = TargetRed)
                    }
                    Row {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.action_cancel))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Button(
                            onClick = { onSave(draftText, selectedFontId, selectedColor, fontSizePx) },
                            colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                        ) {
                            Text(stringResource(R.string.action_save))
                        }
                    }
                }
            }
        }
    }
}
