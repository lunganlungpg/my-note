package com.example.ui.maths

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.maths.NotSupported
import com.example.ui.components.AppButton
import com.example.ui.components.AppField
import com.example.ui.components.AppIcons
import com.example.ui.components.ButtonLook
import com.example.ui.components.bleed
import com.example.ui.components.copyText
import com.example.ui.components.pressable

/** Space between the side of the maths panel and what is in it. */
internal val PANEL_EDGE = 18.dp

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

private val HYPHEN = Regex("(?<![A-Za-z])-(?=[\\d(√πa-z ])")

/** A minus sign as long as a plus, instead of the short hyphen from the keyboard. */
fun withMinus(text: String): String = HYPHEN.replace(text, "−")

/**
 * Symbols that are slow to find on a phone keyboard.
 *
 * @param inset space at the sides of the panel, which the row scrolls through.
 * @param lead something else that belongs to them, in front.
 */
@Composable
fun SymbolKeys(
    keys: List<String>, onKey: (String) -> Unit, modifier: Modifier = Modifier, scrolls: Boolean = true, inset: Dp = PANEL_EDGE, lead: @Composable () -> Unit = {},
) {
    Row(
        modifier.then(if (scrolls) Modifier.bleed(inset).fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = inset) else Modifier),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        lead()
        for (key in keys) {
            val source = remember { MutableInteractionSource() }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .pressable(source, 0.9f)
                    .defaultMinSize(minWidth = 44.dp, minHeight = 40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(source, ripple(), role = Role.Button) { onKey(key) }
                    .semantics { contentDescription = spoken(key) }
                    .padding(horizontal = 11.dp),
            ) { Text(keyFace(key), style = MaterialTheme.typography.titleMedium) }
        }
    }
}

/** What is printed on a key: "sin" for the one that types "sin(". */
fun keyFace(key: String): String = if (key == "(") key else key.removeSuffix("(")

@Composable
fun MathsField(
    value: TextFieldValue,
    onChange: (TextFieldValue) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    lines: Int = 1,
    numbers: Boolean = false,
) = AppField(
    value, onChange, modifier.fillMaxWidth(), label = label, hint = hint, minLines = lines, maxLines = if (lines == 1) 1 else 8,
    keyboardOptions = KeyboardOptions(
        capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
        keyboardType = if (numbers && lines == 1) KeyboardType.Decimal else KeyboardType.Text,
    ),
)

/**
 * What came out, in the blue of every answer, or why nothing did.
 *
 * @param isTable the text is only the title of the [details], which can be long, so the buttons come first.
 */
@Composable
fun ResultCard(
    result: Result<String>?,
    onInsert: (() -> Unit)?,
    modifier: Modifier = Modifier,
    copy: String? = result?.getOrNull(),
    isTable: Boolean = false,
    details: @Composable ColumnScope.() -> Unit = {},
) {
    if (result == null) return
    val context = LocalContext.current
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("maths_result"),
    ) {
        if (result.isFailure) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(AppIcons.Problem, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 1.dp).size(21.dp))
                Text(problem(result.exceptionOrNull()), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            val text = withMinus(result.getOrThrow())
            SelectionContainer {
                Text(
                    text, style = if (text.length < 26 && !isTable) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                    color = if (isTable) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
                )
            }
            if (!isTable) details()
            if (onInsert != null || copy != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp, bottom = if (isTable) 6.dp else 0.dp)) {
                    if (onInsert != null) AppButton("Put on page", onInsert, Modifier.testTag("insert_result"), ButtonLook.MAIN, AppIcons.Edit)
                    if (copy != null) AppButton("Copy", { context.copyText(copy) }, icon = AppIcons.Copy)
                }
            }
            if (isTable) details()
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
fun Hint(text: String) = Text(withMinus(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
