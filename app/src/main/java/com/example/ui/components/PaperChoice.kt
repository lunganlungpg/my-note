package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.PaperStyle
import com.example.render.InkPalette
import com.example.ui.theme.LocalIsDark

/** Four small sheets to choose the paper from. */
@Composable
fun PaperChoice(selected: PaperStyle, onSelect: (PaperStyle) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (style in PaperStyle.entries) {
            val active = style == selected
            val source = remember { MutableInteractionSource() }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f).testTag("paper_${style.name}").pressable(source, 0.95f)
                    .selectable(active, source, indication = null, role = Role.RadioButton) { onSelect(style) },
            ) {
                PaperSample(style, active)
                Text(
                    style.label, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                    color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 7.dp),
                )
            }
        }
    }
}

@Composable
private fun PaperSample(style: PaperStyle, active: Boolean) {
    val palette = if (LocalIsDark.current) InkPalette.DARK else InkPalette.LIGHT
    val shape = RoundedCornerShape(8.dp)
    val edge = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(60.dp).clip(shape).border(if (active) 2.dp else 1.dp, edge, shape)) {
        drawRect(Color(palette.paper))
        // A little stronger than on the page: at this size the real lines would hardly show
        val line = Color(palette.strongLine)
        val step = 10.5.dp.toPx()
        val thin = 0.9.dp.toPx()
        val across = generateSequence(step * 0.6f) { it + step }.takeWhile { it < size.width }.toList()
        val down = generateSequence(step * 0.6f) { it + step }.takeWhile { it < size.height }.toList()
        when (style) {
            PaperStyle.GRID -> {
                for (x in across) drawLine(line, Offset(x, 0f), Offset(x, size.height), thin)
                for (y in down) drawLine(line, Offset(0f, y), Offset(size.width, y), thin)
            }
            PaperStyle.DOTTED -> for (x in across) for (y in down) drawCircle(line, 1.2.dp.toPx(), Offset(x, y))
            PaperStyle.RULED -> {
                for (y in down) drawLine(line, Offset(0f, y), Offset(size.width, y), thin)
                drawLine(Color(palette.margin), Offset(13.dp.toPx(), 0f), Offset(13.dp.toPx(), size.height), 1.2.dp.toPx())
            }
            PaperStyle.BLANK -> Unit
        }
    }
}
