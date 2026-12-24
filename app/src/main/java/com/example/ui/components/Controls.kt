package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalIsDark

enum class ButtonLook {
    /** The one thing most people want here, in ink. */
    MAIN,

    /** Everything else, on a panel or a sheet. */
    QUIET,

    /** The same on the desk, where a grey button would disappear. */
    PAPER,

    /** Removes something. */
    DANGER,
}

@Composable
fun AppButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    look: ButtonLook = ButtonLook.QUIET,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    small: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val back = when (look) {
        ButtonLook.MAIN -> colors.secondary
        ButtonLook.QUIET -> colors.surfaceVariant
        ButtonLook.PAPER -> colors.surface
        ButtonLook.DANGER -> colors.errorContainer
    }
    val front = when (look) {
        ButtonLook.MAIN -> colors.onSecondary
        ButtonLook.DANGER -> colors.onErrorContainer
        else -> colors.onSurface
    }
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(if (small) 12.dp else 14.dp)
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .pressable(source, 0.965f)
            .alpha(if (enabled) 1f else 0.38f)
            .defaultMinSize(minWidth = 48.dp, minHeight = if (small) 40.dp else 46.dp)
            .clip(shape)
            .background(back)
            .clickable(source, ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (small) 13.dp else 17.dp, vertical = 8.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = front, modifier = Modifier.size(if (small) 19.dp else 21.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = front, textAlign = TextAlign.Center)
    }
}

/** A round button for the one action that matters most: answer, send, a new note. */
@Composable
fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 46.dp, iconSize: Dp = 22.dp, enabled: Boolean = true) {
    val source = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .pressable(source, 0.9f)
            .clip(CircleShape)
            .background(if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(source, ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Icon(
            icon, contentDescription = null, modifier = Modifier.size(iconSize),
            tint = if (enabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.outline,
        )
    }
}

/** Shows whether something is on. The row around it is what people tap. */
@Composable
fun Toggle(checked: Boolean, modifier: Modifier = Modifier) {
    val at by animateFloatAsState(if (checked) 1f else 0f, Motion.lively(), label = "toggle")
    val on = MaterialTheme.colorScheme.primary
    val off = if (LocalIsDark.current) Color(0xFF4A4E58) else Color(0xFFC9CDD6)
    Canvas(modifier.size(width = 50.dp, height = 30.dp)) {
        val middle = size.height / 2
        drawRoundRect(lerp(off, on, at.coerceIn(0f, 1f)), cornerRadius = CornerRadius(middle))
        val share = if (layoutDirection == LayoutDirection.Rtl) 1f - at else at
        val x = middle + (size.width - size.height) * share
        drawCircle(Color.Black.copy(alpha = 0.10f), middle - 2.dp.toPx(), Offset(x, middle + 0.8.dp.toPx()))
        drawCircle(Color.White, middle - 3.dp.toPx(), Offset(x, middle))
    }
}

/** Two to four choices side by side. The marked one slides to where you tap. */
@Composable
fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier, tag: ((T) -> String)? = null) {
    val index = options.indexOf(selected).coerceAtLeast(0)
    val place = animateFloatAsState(index.toFloat(), Motion.soft(), label = "segment")
    val colors = MaterialTheme.colorScheme
    val thumb = if (LocalIsDark.current) Color(0xFF50545E) else colors.surface
    Row(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceVariant)
            .padding(3.dp)
            .drawBehind {
                val width = size.width / options.size
                val at = if (layoutDirection == LayoutDirection.Rtl) options.lastIndex - place.value else place.value
                val radius = CornerRadius(11.dp.toPx())
                drawRoundRect(Color.Black.copy(alpha = 0.07f), Offset(width * at, 1.dp.toPx()), Size(width, size.height), radius)
                drawRoundRect(thumb, Offset(width * at, 0f), Size(width, size.height), radius)
            },
    ) {
        for (option in options) {
            val active = option == selected
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.weight(1f)
                    .then(if (tag != null) Modifier.testTag(tag(option)) else Modifier)
                    .heightIn(min = 40.dp)
                    .selectable(active, remember { MutableInteractionSource() }, indication = null, role = Role.RadioButton) { onSelect(option) }
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            ) {
                Text(label(option), style = MaterialTheme.typography.labelLarge, color = if (active) colors.onSurface else colors.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * A thin line with a round handle.
 *
 * @param mark drawn inside the handle, for example the thickness of the pen.
 * @param track replaces the plain line, for example with the colours to choose from.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSlider(
    value: Float,
    onChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    label: String,
    modifier: Modifier = Modifier,
    mark: (@Composable () -> Unit)? = null,
    track: Brush? = null,
) {
    val colors = MaterialTheme.colorScheme
    val share = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    Slider(
        value = value.coerceIn(range),
        onValueChange = onChange,
        valueRange = range,
        modifier = modifier.semantics { contentDescription = label },
        thumb = {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(28.dp).softShadow(CircleShape, 4.dp).background(Color.White, CircleShape).border(0.8.dp, Color(0x1A20242F), CircleShape),
            ) { mark?.invoke() }
        },
        track = {
            Canvas(Modifier.fillMaxWidth().height(if (track != null) 10.dp else 4.dp)) {
                val radius = CornerRadius(size.height / 2)
                if (track != null) {
                    drawRoundRect(track, cornerRadius = radius)
                } else {
                    drawRoundRect(colors.outlineVariant, cornerRadius = radius)
                    val filled = size.width * share
                    drawRoundRect(colors.onSurface, topLeft = if (layoutDirection == LayoutDirection.Rtl) Offset(size.width - filled, 0f) else Offset.Zero, size = Size(filled, size.height), cornerRadius = radius)
                }
            }
        },
    )
}

@Composable
private fun fieldColors(container: Color): TextFieldColors = MaterialTheme.colorScheme.let { c ->
    TextFieldDefaults.colors(
        focusedContainerColor = container, unfocusedContainerColor = container, disabledContainerColor = container, errorContainerColor = container,
        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent, errorIndicatorColor = Color.Transparent,
        focusedLabelColor = c.primary, unfocusedLabelColor = c.onSurfaceVariant, cursorColor = c.primary,
        focusedPlaceholderColor = c.onSurfaceVariant, unfocusedPlaceholderColor = c.onSurfaceVariant,
        focusedLeadingIconColor = c.onSurfaceVariant, unfocusedLeadingIconColor = c.onSurfaceVariant,
    )
}

/** Somewhere to type. The one being typed in has a blue edge. */
@Composable
fun AppField(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    hint: String? = null,
    minLines: Int = 1,
    maxLines: Int = 1,
    container: Color = MaterialTheme.colorScheme.surfaceVariant,
    shape: Shape = RoundedCornerShape(16.dp),
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    TextField(
        value = value, onValueChange = onChange,
        modifier = modifier.border(1.6.dp, if (focused) MaterialTheme.colorScheme.primary else Color.Transparent, shape),
        textStyle = textStyle,
        label = label?.let { { Text(it) } }, placeholder = hint?.let { { Text(it, style = textStyle, maxLines = maxLines) } },
        leadingIcon = leading, trailingIcon = trailing, visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        singleLine = maxLines == 1, minLines = minLines, maxLines = maxLines,
        interactionSource = source, shape = shape, colors = fieldColors(container),
    )
}

/** The same for text whose cursor the app moves, such as formulas typed with the symbol keys. */
@Composable
fun AppField(
    value: TextFieldValue,
    onChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    hint: String? = null,
    minLines: Int = 1,
    maxLines: Int = 1,
    container: Color = MaterialTheme.colorScheme.surfaceVariant,
    shape: Shape = RoundedCornerShape(16.dp),
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    TextField(
        value = value, onValueChange = onChange,
        modifier = modifier.border(1.6.dp, if (focused) MaterialTheme.colorScheme.primary else Color.Transparent, shape),
        textStyle = textStyle,
        label = label?.let { { Text(it) } }, placeholder = hint?.let { { Text(it, style = textStyle, maxLines = maxLines) } },
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        singleLine = maxLines == 1, minLines = minLines, maxLines = maxLines,
        interactionSource = source, shape = shape, colors = fieldColors(container),
    )
}
