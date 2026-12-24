package com.example.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

/** A line at the bottom that tells what happened, with at most one thing to do about it. */
@Composable
fun MessageBar(text: String, actionLabel: String?, onAction: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        modifier = modifier.widthIn(max = 520.dp).softShadow(shape).semantics { liveRegion = LiveRegionMode.Polite }.testTag("message_bar"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 50.dp).padding(start = 18.dp, end = if (actionLabel == null) 18.dp else 6.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f, fill = false).padding(vertical = 11.dp))
            if (actionLabel != null) {
                TextButton(onAction, Modifier.testTag("message_action")) {
                    Text(actionLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.inversePrimary)
                }
            }
        }
    }
}

@Composable
fun AppMenu(open: Boolean, onClose: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = DropdownMenu(
    expanded = open, onDismissRequest = onClose, modifier = modifier.widthIn(min = 210.dp),
    shape = RoundedCornerShape(20.dp), containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp, shadowElevation = 12.dp, border = paperEdge(),
    content = content,
)

/** @param chosen for menus where one of the lines is the current choice. */
@Composable
fun AppMenuItem(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, chosen: Boolean = false, danger: Boolean = false,
) {
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(
        text = { Text(text, style = MaterialTheme.typography.titleMedium) },
        onClick = onClick,
        modifier = modifier,
        leadingIcon = icon?.let { { Icon(it, contentDescription = null, modifier = Modifier.size(23.dp)) } },
        trailingIcon = if (chosen) { { Icon(AppIcons.Check, contentDescription = "Chosen", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp)) } } else null,
        colors = MenuDefaults.itemColors(textColor = color, leadingIconColor = color),
        contentPadding = PaddingValues(horizontal = 18.dp),
    )
}

@Composable
fun AppDialog(
    title: String,
    onDismiss: () -> Unit,
    confirm: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismiss: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss, confirmButton = confirm, modifier = modifier, dismissButton = dismiss,
    title = { Text(title) }, text = content,
    shape = RoundedCornerShape(28.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 0.dp,
)

/** Asks before something that can't be taken back. */
@Composable
fun ConfirmDialog(title: String, detail: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit, keep: String = "Keep") = AppDialog(
    title, onDismiss,
    confirm = { AppButton(action, onConfirm, look = ButtonLook.DANGER) },
    dismiss = { AppButton(keep, onDismiss) },
) { Text(detail, style = MaterialTheme.typography.bodyLarge) }

@Composable
fun RenameDialog(title: String, onRename: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(title, TextRange(0, title.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AppDialog(
        "Rename note", onDismiss,
        confirm = { AppButton("Save", { onRename(text.text) }, Modifier.testTag("rename_confirm"), ButtonLook.MAIN) },
        dismiss = { AppButton("Cancel", onDismiss) },
    ) {
        AppField(
            text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus).testTag("rename_field"),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onRename(text.text) }),
        )
    }
}
