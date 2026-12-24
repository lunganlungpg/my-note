package com.example.ui.maths

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import kotlinx.coroutines.awaitCancellation

private val EXTRA_KEYS = listOf("sin⁻¹(", "cos⁻¹(", "tan⁻¹(", "log(", "e", "!", "%", "|", ",")
private val KEYPAD = listOf(
    listOf("(", ")", "√(", "^", "⌫"),
    listOf("7", "8", "9", "÷", "sin("),
    listOf("4", "5", "6", "×", "cos("),
    listOf("1", "2", "3", "−", "tan("),
    listOf("0", ".", "π", "+", "ln("),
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

    fun press(key: String) {
        input = when {
            key == "⌫" -> if (finished) TextFieldValue("") else input.backspaced()
            // After = a digit starts afresh, an operator carries on with the result
            finished && value != null && key.first().let { it.isDigit() || it.isLetter() || it in "√(|.π" } -> TextFieldValue("").typed(key)
            finished && value != null -> value.display().let { TextFieldValue(it, TextRange(it.length)) }.typed(key)
            else -> input.typed(key)
        }
        finished = false
    }

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        // The keypad below replaces the phone's keyboard, but the cursor and a real keyboard still work
        InterceptPlatformTextInput(interceptor = { _, _ -> awaitCancellation() }) {
            BasicTextField(
                input, { input = it; finished = false },
                textStyle = LocalTextStyle.current.merge(MaterialTheme.typography.titleLarge).copy(color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.End),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                maxLines = 3,
                modifier = Modifier.fillMaxWidth().heightIn(min = 30.dp).semantics { contentDescription = "Calculation" }.testTag("calculator_input"),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 38.dp)) {
            value?.alternate()?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(
                when {
                    value != null -> "= ${value.display()}"
                    finished && result != null -> problem(result.exceptionOrNull())
                    else -> ""
                },
                style = if (value != null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.bodyLarge,
                color = if (value != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }.testTag("calculator_result"),
            )
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton({ onDegrees(!inDegrees) }, Modifier.testTag("angle_unit")) { Text(if (inDegrees) "Degrees" else "Radians") }
        TextButton({ input = TextFieldValue(""); finished = false }, enabled = input.text.isNotEmpty()) { Text("Clear") }
        TextButton({ value?.let { context.copyText(it.display()) } }, enabled = value != null) { Text("Copy") }
        TextButton(
            { value?.let { onInsert(if (hasSum) "${input.text.trim()} = ${it.display()}" else it.display()) } },
            enabled = value != null, modifier = Modifier.testTag("insert_result"),
        ) { Text("Put on page") }
    }
    SymbolKeys(EXTRA_KEYS, ::press)
    for (row in KEYPAD) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (key in row) Key(key, Modifier.weight(1f)) { press(key) }
        }
    }
    Key("=", Modifier.fillMaxWidth(), strong = true) {
        finished = true
        if (value != null && hasSum) {
            val line = "${input.text.trim()} = ${value.display()}"
            history = (listOf(line) + history.filterNot { it == line }).take(20)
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
private fun Key(key: String, modifier: Modifier, strong: Boolean = false, onClick: () -> Unit) {
    val digit = key.first().isDigit() || key == "."
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(46.dp)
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
            if (key == "(") key else key.removeSuffix("("), style = MaterialTheme.typography.titleLarge,
            color = if (strong) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        )
    }
}
