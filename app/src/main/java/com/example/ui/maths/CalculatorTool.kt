package com.example.ui.maths

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.graphing.MathExpressionEvaluator
import com.example.maths.ComputedValue
import com.example.maths.NotSupported
import com.example.maths.Numbers
import com.example.ui.components.copyText
import com.example.ui.components.windowHeight
import kotlinx.coroutines.awaitCancellation

private val EXTRA_KEYS = listOf("ln(", "log(", "e", "!", "%", "sin⁻¹(", "cos⁻¹(", "tan⁻¹(", "|", ",")
private val KEYPAD = listOf(
    listOf("(", ")", "√(", "^", "⌫"),
    listOf("7", "8", "9", "÷", "sin("),
    listOf("4", "5", "6", "×", "cos("),
    listOf("1", "2", "3", "−", "tan("),
    listOf("0", ".", "π", "+", "="),
)

// On a phone held sideways: four rows, so everything is visible at once
private val LOW_EXTRA_KEYS = listOf("log(", "%", "sin⁻¹(", "cos⁻¹(", "tan⁻¹(", "|", ",")
private val LOW_KEYPAD = listOf(
    listOf("7", "8", "9", "÷", "(", ")", "⌫"),
    listOf("4", "5", "6", "×", "√(", "^", "ln("),
    listOf("1", "2", "3", "−", "sin(", "cos(", "tan("),
    listOf("0", ".", "π", "+", "e", "!", "="),
)

/** The value of what has been typed so far, or null while it is unfinished. */
fun calculate(text: String, inDegrees: Boolean): Result<ComputedValue> = runCatching {
    val node = MathExpressionEvaluator.parseExpression(text).getOrElse { throw NotSupported(it.message ?: "Check what you typed.") }
    val unknown = MathExpressionEvaluator.unknownsIn(node)
    if (unknown.isNotEmpty()) throw NotSupported("What is ${unknown.first()}? Use Equations to solve for a letter.")
    val value = Numbers.evaluate(node, inDegrees)
    if (value.decimal.isNaN()) throw NotSupported("That has no real answer.")
    value
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun CalculatorTool(inDegrees: Boolean, onDegrees: (Boolean) -> Unit, onInsert: (String) -> Unit) {
    val context = LocalContext.current
    var input by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var history by rememberSaveable { mutableStateOf(listOf<String>()) }
    var finished by rememberSaveable { mutableStateOf(false) }
    val result = remember(input.text, inDegrees) { if (input.text.isBlank()) null else calculate(input.text, inDegrees) }
    val value = result?.getOrNull()
    val hasSum = input.text.any { !it.isDigit() && it != '.' }
    val room = windowHeight()
    val low = room < 480.dp

    fun press(key: String) {
        if (key == "=") {
            finished = true
            if (value != null && hasSum) {
                val line = "${input.text.trim()} = ${value.display()}"
                history = (listOf(line) + history.filterNot { it == line }).take(20)
            }
            return
        }
        input = when {
            key == "⌫" -> if (finished) TextFieldValue("") else input.backspaced()
            // After = a digit starts afresh, an operator carries on with the result
            finished && value != null && key.first().let { it.isDigit() || it.isLetter() || it in "√(|.π" } -> TextFieldValue("").typed(key)
            finished && value != null -> value.display().let { TextFieldValue(it, TextRange(it.length)) }.typed(key)
            else -> input.typed(key)
        }
        finished = false
    }

    val sum: @Composable (Modifier) -> Unit = { modifier ->
        // The keypad below replaces the phone's keyboard, but the cursor and a real keyboard still work
        InterceptPlatformTextInput(interceptor = { _, _ -> awaitCancellation() }) {
            BasicTextField(
                input, { input = it; finished = false },
                textStyle = LocalTextStyle.current.merge(MaterialTheme.typography.titleLarge).copy(color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.End),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                maxLines = if (low) 1 else 3, singleLine = low,
                modifier = modifier.heightIn(min = 30.dp).semantics { contentDescription = "Calculation" }.testTag("calculator_input"),
            )
        }
    }
    val answer: @Composable (Modifier) -> Unit = { modifier ->
        Text(
            when {
                value != null -> "= ${value.display()}"
                finished && result != null -> problem(result.exceptionOrNull())
                else -> ""
            },
            style = if (value != null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.bodyLarge,
            color = if (value != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End, maxLines = if (low) 1 else 2, overflow = TextOverflow.Ellipsis,
            modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("calculator_result"),
        )
    }
    val display = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
    if (low) {
        Row(display.height(42.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            sum(Modifier.weight(1f))
            answer(Modifier.widthIn(max = 220.dp))
        }
    } else {
        Column(display.padding(horizontal = 16.dp, vertical = if (room < 680.dp) 4.dp else 10.dp)) {
            sum(Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 38.dp)) {
                value?.alternate()?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                answer(Modifier.weight(1f))
            }
        }
    }
    val actions: @Composable () -> Unit = {
        Action("Put on page", { value?.let { onInsert(if (hasSum) "${input.text.trim()} = ${it.display()}" else it.display()) } }, Modifier.testTag("insert_result"), enabled = value != null)
        Action("Copy", { value?.let { context.copyText(it.display()) } }, enabled = value != null)
        Action("Clear", { input = TextFieldValue(""); finished = false }, enabled = input.text.isNotEmpty())
        Action(if (inDegrees) "Angles: degrees" else "Angles: radians", { onDegrees(!inDegrees) }, Modifier.testTag("angle_unit"))
    }
    if (low) {
        Row(Modifier.fillMaxWidth().height(40.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            actions()
            SymbolKeys(LOW_EXTRA_KEYS, ::press, scrolls = false)
        }
    } else {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) { actions() }
        SymbolKeys(EXTRA_KEYS, ::press)
    }
    for (row in if (low) LOW_KEYPAD else KEYPAD) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (key in row) Key(key, Modifier.weight(1f).height(if (low) 40.dp else if (room < 680.dp) 40.dp else 48.dp), strong = key == "=") { press(key) }
        }
    }
    if (history.isNotEmpty()) {
        Hint("Earlier")
        for (line in history) {
            Text(
                line, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .clickable(onClickLabel = "Use again") { line.substringBeforeLast(" = ").let { input = TextFieldValue(it, TextRange(it.length)) }; finished = false }
                    .padding(horizontal = 8.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun Action(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    TextButton(onClick, modifier, enabled = enabled) { Text(text, maxLines = 1, softWrap = false) }

@Composable
private fun Key(key: String, modifier: Modifier, strong: Boolean = false, onClick: () -> Unit) {
    val digit = key.first().isDigit() || key == "."
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(
                when {
                    strong -> MaterialTheme.colorScheme.primary
                    digit -> MaterialTheme.colorScheme.surfaceVariant
                    else -> MaterialTheme.colorScheme.secondaryContainer
                },
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (key == "=") "equals" else spoken(key) }
            .testTag("key_${if (key == "⌫") "delete" else key.removeSuffix("(").ifEmpty { "open" }}"),
    ) {
        Text(
            if (key == "(") key else key.removeSuffix("("), style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false,
            color = if (strong) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        )
    }
}
