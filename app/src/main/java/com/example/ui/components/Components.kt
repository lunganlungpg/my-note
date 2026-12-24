package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import com.example.ui.theme.Handwritten
import com.example.ui.theme.LocalIsDark

/** The thin edge around anything that lies on the paper. */
@Composable
fun paperEdge(): BorderStroke =
    BorderStroke(0.8.dp, if (LocalIsDark.current) Color.White.copy(alpha = 0.08f) else Color(0xFF20242F).copy(alpha = 0.08f))

/** For bars and keys of a fixed size: their text grows with the phone's setting only as far as it fits. */
@Composable
fun SteadyText(largest: Float = 1.2f, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(largest)), content = content)
}

/** Lets a row that scrolls sideways run to the edge of a panel whose content keeps [by] away from it. */
fun Modifier.bleed(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = 2 * extra))
    layout((placeable.width - 2 * extra).coerceAtLeast(0), placeable.height) { placeable.place(-extra, 0) }
}

/** A small piece of paper with tools on it, lying on the page. */
@Composable
fun Island(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    content: @Composable () -> Unit,
) {
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = paperEdge(),
        modifier = modifier.softShadow(shape),
        content = content,
    )
}

/** An icon to tap. The one that is switched on is underlined. */
@Composable
fun ToolButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    size: Dp = 48.dp,
    iconSize: Dp = 24.dp,
    tint: Color = MaterialTheme.colorScheme.onSurface,
) {
    val source = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .clickable(source, ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = label
                if (selected) this.selected = true
            },
    ) {
        Box(Modifier.pressable(source, 0.86f).penUnderline(selected).padding(horizontal = 1.dp, vertical = 5.dp)) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize).alpha(if (enabled) 1f else 0.28f))
        }
    }
}

@Composable
fun PanelHeader(title: String, onClose: () -> Unit, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 4.dp),
    ) {
        Text(
            title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        actions()
        ToolButton(AppIcons.Close, "Close", onClose, Modifier.testTag("panel_close"), iconSize = 22.dp)
    }
}

/**
 * Words in a row where exactly one is chosen, underlined with the pen. Scrolls sideways when it doesn't fit.
 *
 * @param inset space at both ends that scrolls along, so the row runs to the edge of its panel.
 * @param follow scrolls the active choice into view. Not for rows inside a list, which would move too.
 */
@Composable
fun <T> ChoiceRow(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    tag: ((T) -> String)? = null,
    inset: Dp = 0.dp,
    follow: Boolean = false,
) {
    val activeChoice = remember { BringIntoViewRequester() }
    var activeSize by remember { mutableStateOf(IntSize.Zero) }
    val neighbour = with(LocalDensity.current) { 56.dp.toPx() }
    if (follow) {
        LaunchedEffect(selected) {
            withFrameNanos { }
            // Together with a piece of what lies beside it, so it is clear that there is more
            activeChoice.bringIntoView(Rect(-neighbour, 0f, activeSize.width + neighbour, activeSize.height.toFloat()))
        }
    }
    val style = MaterialTheme.typography.titleMedium
    Row(
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        modifier = modifier.horizontalScroll(rememberScrollState()).padding(horizontal = inset),
    ) {
        for (option in options) {
            val active = option == selected
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .then(if (tag != null) Modifier.testTag(tag(option)) else Modifier)
                    .then(if (active) Modifier.bringIntoViewRequester(activeChoice).onSizeChanged { activeSize = it } else Modifier)
                    .heightIn(min = 44.dp)
                    .selectable(active, remember { MutableInteractionSource() }, indication = null, role = Role.RadioButton) { onSelect(option) },
            ) {
                // The bold word holds the space, so nothing moves when another one is chosen
                Text(label(option), style = style, fontWeight = FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.alpha(0f).clearAndSetSemantics { })
                Text(
                    label(option), style = style, maxLines = 1,
                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                    color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.penUnderline(active).padding(vertical = 7.dp),
                )
            }
        }
    }
}

/**
 * A second row of choices under a [ChoiceRow]: quieter, so the two levels don't look alike.
 *
 * @param inset the space at the sides of the panel, which the row scrolls through.
 */
@Composable
fun <T> ChipRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier, tag: ((T) -> String)? = null, inset: Dp = 0.dp) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.bleed(inset).horizontalScroll(rememberScrollState()).padding(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (option in options) {
            val active = option == selected
            val source = remember { MutableInteractionSource() }
            Text(
                label(option), style = MaterialTheme.typography.labelLarge, maxLines = 1, color = if (active) colors.onSurface else colors.onSurfaceVariant,
                modifier = Modifier
                    .then(if (tag != null) Modifier.testTag(tag(option)) else Modifier)
                    .pressable(source, 0.95f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (active) colors.surfaceContainerHighest else Color.Transparent)
                    .selectable(active, source, indication = null, role = Role.RadioButton) { onSelect(option) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    }
}

/** Rows that belong together, on one sheet with thin lines between them. */
class GroupScope {
    internal val rows = mutableListOf<@Composable () -> Unit>()

    fun row(content: @Composable () -> Unit) {
        rows += content
    }
}

@Composable
fun Group(modifier: Modifier = Modifier, lineInset: Dp = 56.dp, build: GroupScope.() -> Unit) {
    val rows = GroupScope().apply(build).rows
    if (rows.isEmpty()) return
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface, modifier = modifier.fillMaxWidth()) {
        Column {
            rows.forEachIndexed { index, row ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = lineInset), thickness = 0.8.dp, color = MaterialTheme.colorScheme.outlineVariant)
                row()
            }
        }
    }
}

@Composable
private fun RowScope.RowText(title: String, detail: String?, color: Color) {
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = color)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 1.dp))
    }
}

/** Something that is on or off. @param inset space at the sides; rows in a [Group] need it, rows in a panel have their own. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    icon: ImageVector? = null,
    inset: Dp = 16.dp,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 58.dp)
            .padding(horizontal = inset, vertical = 9.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
        RowText(title, detail, MaterialTheme.colorScheme.onSurface)
        Toggle(checked)
    }
}

/** A line to tap. */
@Composable
fun MenuRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    danger: Boolean = false,
    enabled: Boolean = true,
    leadsOn: Boolean = false,
    inset: Dp = 16.dp,
) {
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f)
            .heightIn(min = 54.dp)
            .padding(horizontal = inset, vertical = 8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
        RowText(title, detail, color)
        if (leadsOn) Icon(AppIcons.CaretRight, contentDescription = null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(17.dp))
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 6.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
    )
}

/** Friendly explanation for a screen with nothing on it yet, written like a remark in pencil. */
@Composable
fun EmptyState(title: String, detail: String, modifier: Modifier = Modifier, action: @Composable ColumnScope.() -> Unit = {}) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 44.dp),
    ) {
        Text(title, fontFamily = Handwritten, fontSize = 34.sp, lineHeight = 38.sp, textAlign = TextAlign.Center)
        Text(
            detail, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 380.dp).padding(bottom = 8.dp),
        )
        action()
    }
}

/** A round colour sample; the chosen one has a ring around it. */
@Composable
fun ColorDot(color: Color, label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 46.dp) {
    val source = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .selectable(selected, source, indication = null, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Box(
            Modifier.size(size - 8.dp)
                .pressable(source, 0.86f)
                .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                .padding(4.5.dp)
                .background(color, CircleShape)
                .border(0.8.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f), CircleShape),
        )
    }
}
