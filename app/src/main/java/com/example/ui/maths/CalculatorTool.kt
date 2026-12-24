package com.example.ui.maths

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.graphing.MathExpressionEvaluator
import com.example.maths.ComputedValue
import com.example.maths.NotSupported
import com.example.maths.Numbers
import com.example.ui.components.AppButton
import com.example.ui.components.AppIcons
import com.example.ui.components.ButtonLook
import com.example.ui.components.SteadyText
import com.example.ui.components.copyText
import com.example.ui.components.pressable
import com.example.ui.components.windowHeight
import com.example.ui.components.windowWidth
import kotlinx.coroutines.awaitCancellation

private const val DELETE = "⌫"
private val EXTRA_KEYS = listOf("ln(", "log(", "e", "!", "%", "sin⁻¹(", "cos⁻¹(", "tan⁻¹(", "|", ",")
private val KEYPAD = listOf(
    listOf("(", ")", "√(", "^", DELETE),
    listOf("7", "8", "9", "÷", "sin("),
    listOf("4", "5", "6", "×", "cos("),
    listOf("1", "2", "3", "−", "tan("),
    listOf("0", ".", "π", "+", "="),
)

// On a phone held sideways: four rows, so everything is visible at once
private val LOW_EXTRA_KEYS = listOf("log(", "%", "sin⁻¹(", "cos⁻¹(", "tan⁻¹(", "|", ",")
private val LOW_KEYPAD = listOf(
    listOf("7", "8", "9", "÷", "(", ")", DELETE),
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
    val colors = MaterialTheme.colorScheme
    var input by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var history by rememberSaveable { mutableStateOf(listOf<String>()) }
    var finished by rememberSaveable { mutableStateOf(false) }
    val result = remember(input.text, inDegrees) { if (input.text.isBlank()) null else calculate(input.text, inDegrees) }
    val value = result?.getOrNull()
    val hasSum = input.text.any { !it.isDigit() && it != '.' }
    val room = windowHeight()
    val narrow = windowWidth() < 380.dp
    val low = room < 480.dp
    // The sum and its result share a line, so that every key is in sight without scrolling
    val brief = room < 620.dp
    val short = room < 680.dp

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
            key == DELETE -> if (finished) TextFieldValue("") else input.backspaced()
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
                textStyle = LocalTextStyle.current.merge(MaterialTheme.typography.headlineSmall).copy(
                    color = if (value == null) colors.onSurface else colors.onSurfaceVariant, textAlign = TextAlign.End, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp,
                ),
                cursorBrush = SolidColor(colors.primary),
                maxLines = if (brief) 1 else 3, singleLine = brief,
                modifier = modifier.heightIn(min = 28.dp).semantics { contentDescription = "Calculation" }.testTag("calculator_input"),
            )
        }
    }
    val answer: @Composable (Modifier) -> Unit = { modifier ->
        val shown = value?.display()?.let(::withMinus)
        Text(
            when {
                shown != null -> shown
                finished && result != null -> problem(result.exceptionOrNull())
                else -> ""
            },
            style = MaterialTheme.typography.run {
                when {
                    shown == null -> bodyLarge
                    brief -> headlineMedium
                    short || shown.length > 13 -> displaySmall
                    else -> displayMedium
                }
            },
            color = if (shown != null) colors.primary else colors.onSurfaceVariant,
            textAlign = TextAlign.End, maxLines = if (brief) 1 else 2, overflow = TextOverflow.Ellipsis,
            modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("calculator_result"),
        )
    }
    if (brief) {
        Row(Modifier.fillMaxWidth().height(40.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            sum(Modifier.weight(1f))
            answer(Modifier.widthIn(max = windowWidth() * 0.5f))
        }
    } else {
        Column(Modifier.fillMaxWidth().padding(top = if (short) 0.dp else 6.dp)) {
            sum(Modifier.fillMaxWidth())
            // Always the same height, so the keys stay where they are while a number appears above them
            Box(Modifier.fillMaxWidth().heightIn(min = if (short) 42.dp else 52.dp), Alignment.CenterEnd) { answer(Modifier) }
            Text(withMinus(value?.alternate().orEmpty()), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.fillMaxWidth())
        }
    }

    val putOnPage = { value?.let { onInsert(if (hasSum) "${input.text.trim()} = ${it.display()}" else it.display()) }; Unit }
    val angles: @Composable () -> Unit = { AppButton(if (inDegrees) "Degrees" else "Radians", { onDegrees(!inDegrees) }, Modifier.testTag("angle_unit"), small = true) }
    val copy: @Composable () -> Unit = { SquareButton(AppIcons.Copy, "Copy", value != null, low) { value?.let { context.copyText(it.display()) } } }
    val clear: @Composable () -> Unit = { SquareButton(AppIcons.Delete, "Clear", input.text.isNotEmpty(), low) { input = TextFieldValue(""); finished = false } }
    if (low) {
        Row(Modifier.fillMaxWidth().height(40.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            AppButton("Put on page", putOnPage, Modifier.testTag("insert_result"), ButtonLook.MAIN, enabled = value != null, small = true)
            copy(); clear(); angles()
            SymbolKeys(LOW_EXTRA_KEYS, ::press, scrolls = false)
        }
    } else {
        SteadyText {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                AppButton("Put on page", putOnPage, Modifier.weight(1f).testTag("insert_result"), ButtonLook.MAIN, if (narrow) null else AppIcons.Edit, enabled = value != null)
                copy(); clear()
            }
        }
        SymbolKeys(EXTRA_KEYS, ::press, lead = angles)
    }
    val keyHeight = if (low) 40.dp else if (short) 42.dp else 52.dp
    SteadyText {
        Column(verticalArrangement = Arrangement.spacedBy(if (low) 5.dp else 7.dp)) {
            for (row in if (low) LOW_KEYPAD else KEYPAD) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    for (key in row) Key(key, Modifier.weight(1f).height(keyHeight)) { press(key) }
                }
            }
        }
    }
    if (history.isNotEmpty()) {
        Text("Earlier", style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        for (line in history) {
            Text(
                line, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .clickable(onClickLabel = "Use again") { line.substringBeforeLast(" = ").let { input = TextFieldValue(it, TextRange(it.length)) }; finished = false }
                    .padding(vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun SquareButton(icon: ImageVector, label: String, enabled: Boolean, low: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.pressable(source, 0.93f).size(if (low) 40.dp else 46.dp).clip(RoundedCornerShape(if (low) 12.dp else 14.dp)).background(colors.surfaceVariant)
            .clickable(source, ripple(), enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
    ) { Icon(icon, contentDescription = null, tint = if (enabled) colors.onSurface else colors.outline.copy(alpha = 0.6f), modifier = Modifier.size(22.dp)) }
}

private val POWER = buildAnnotatedString {
    append("x")
    withStyle(SpanStyle(fontSize = 0.68.em, baselineShift = BaselineShift(0.55f))) { append("y") }
}

/** Digits lie on keys, signs are blue, functions are grey, so the eye finds each kind at once. */
@Composable
private fun Key(key: String, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val equals = key == "="
    val digit = key.first().isDigit() || key == "." || key == "π"
    val sign = key in "÷×−+"
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .pressable(source, 0.93f)
            .clip(RoundedCornerShape(15.dp))
            .background(if (equals) colors.primary else if (digit) colors.surfaceVariant else Color.Transparent)
            .clickable(source, ripple(), role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (equals) "equals" else spoken(key) }
            .testTag("key_${if (key == DELETE) "delete" else key.removeSuffix("(").ifEmpty { "open" }}"),
    ) {
        when {
            key == DELETE -> Icon(AppIcons.Backspace, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(25.dp))
            equals -> Icon(AppIcons.Equals, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(26.dp))
            else -> Text(
                if (key == "^") POWER else AnnotatedString(keyFace(key)), maxLines = 1, softWrap = false,
                style = if (digit) MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                else if (sign) MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold) else MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                color = if (digit) colors.onSurface else if (sign) colors.primary else colors.onSurfaceVariant,
            )
        }
    }
}
