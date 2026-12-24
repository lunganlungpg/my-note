package com.example.ui.maths

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.example.maths.NotSupported
import com.example.ui.components.copyText

/** Puts [text] where the cursor is, replacing any selection. */
fun TextFieldValue.typed(text: String): TextFieldValue {
    val start = selection.min
    val next = this.text.replaceRange(start, selection.max, text)
    return TextFieldValue(next, TextRange(start + text.length))
}

/** Deletes the selection, or the piece before the cursor: "sin(" goes in one step. */
fun TextFieldValue.backspaced(): TextFieldValue {
    if (!selection.collapsed) return typed("")
    val end = selection.min
    if (end == 0) return this
    val before = text.substring(0, end)
    val word = Regex("(sin⁻¹|cos⁻¹|tan⁻¹|[a-z]+|√)\\($").find(before)?.value
    val start = end - (word?.length ?: 1)
    return TextFieldValue(text.removeRange(start, end), TextRange(start))
}

private val SPOKEN = mapOf(
    "²" to "squared", "^" to "to the power of", "√(" to "square root", "π" to "pi", "÷" to "divided by", "×" to "times",
    "−" to "minus", "⌫" to "Delete", "(" to "open bracket", ")" to "close bracket", "|" to "absolute value bar", "!" to "factorial",
)

fun spoken(key: String): String = SPOKEN[key] ?: key.removeSuffix("(")

/** Symbols that are slow to find on a phone keyboard. */
@Composable
fun SymbolKeys(keys: List<String>, onKey: (String) -> Unit, modifier: Modifier = Modifier, scrolls: Boolean = true) {
    Row(modifier.then(if (scrolls) Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()) else Modifier), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (key in keys) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .defaultMinSize(minWidth = 44.dp, minHeight = 40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(role = Role.Button) { onKey(key) }
                    .semantics { contentDescription = spoken(key) }
                    .padding(horizontal = 10.dp),
            ) { Text(if (key == "(") key else key.removeSuffix("("), style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
fun MathsField(
    value: TextFieldValue,
    onChange: (TextFieldValue) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    lines: Int = 1,
    numbers: Boolean = false,
) {
    OutlinedTextField(
        value, onChange,
        label = { Text(label) },
        placeholder = hint?.let { { Text(it) } },
        singleLine = lines == 1,
        minLines = lines,
        maxLines = if (lines == 1) 1 else 8,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
            keyboardType = if (numbers && lines == 1) KeyboardType.Decimal else KeyboardType.Text,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

/** What came out, or why nothing did. */
@Composable
fun ResultCard(
    result: Result<String>?,
    onInsert: (() -> Unit)?,
    modifier: Modifier = Modifier,
    copy: String? = result?.getOrNull(),
    details: @Composable ColumnScope.() -> Unit = {},
) {
    if (result == null) return
    val context = LocalContext.current
    val failed = result.isFailure
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (failed) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primaryContainer,
        contentColor = if (failed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }.testTag("maths_result"),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (failed) {
                Text(problem(result.exceptionOrNull()), style = MaterialTheme.typography.bodyLarge)
            } else {
                SelectionContainer {
                    Column { Text(result.getOrThrow(), style = MaterialTheme.typography.titleLarge) }
                }
                details()
                if (onInsert != null || copy != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (onInsert != null) TextButton(onInsert, Modifier.testTag("insert_result")) { Text("Put on page") }
                        if (copy != null) TextButton({ context.copyText(copy) }) { Text("Copy") }
                    }
                }
            }
        }
    }
}

fun problem(error: Throwable?): String = when (error) {
    is NotSupported -> error.message ?: "That can't be worked out here."
    is IllegalArgumentException -> error.message ?: "Check what you typed."
    is ArithmeticException -> "That is undefined, for example a division by zero."
    else -> "That can't be worked out here."
}

@Composable
fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
