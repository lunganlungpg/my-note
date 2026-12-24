package com.example.ui.maths

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.example.graphing.MathExprNode
import com.example.graphing.MathExpressionEvaluator
import com.example.maths.Calculus
import com.example.maths.EquationSolver
import com.example.maths.NotSupported
import com.example.maths.Numbers
import com.example.maths.Solution
import com.example.ui.components.ChoiceRow

private val EQUATION_KEYS = listOf("x", "y", "=", "²", "^", "√(", "(", ")", "÷", "−", "π")
private val FUNCTION_KEYS = listOf("x", "²", "^", "√(", "sin(", "cos(", "tan(", "ln(", "e", "π", "(", ")", "÷")

/** Exact solutions of one equation, or of several solved together. */
@Composable
fun EquationTool(onInsert: (String) -> Unit, onOpenGraph: (String?) -> Unit) {
    var input by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var result by remember { mutableStateOf<Result<Solution>?>(null) }
    MathsField(
        input, { input = it; result = null }, "Equation", Modifier.testTag("equation_input"),
        hint = "x² − 5x + 6 = 0", lines = 2,
    )
    SymbolKeys(EQUATION_KEYS, { input = input.typed(it); result = null })
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ result = EquationSolver.solve(input.text) }, enabled = input.text.isNotBlank(), modifier = Modifier.testTag("equation_solve")) { Text("Solve") }
        val single = input.text.lines().singleOrNull { it.isNotBlank() }
        TextButton({ onOpenGraph(single) }, enabled = single != null) { Text("Show graph") }
    }
    val shown = result?.map { it.inline() }
    ResultCard(shown, onInsert = { shown?.getOrNull()?.let { onInsert(input.text.lines().filter(String::isNotBlank).joinToString("\n") + "\n" + it) } }) {
        result?.getOrNull()?.notes?.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
    if (result == null) Hint("For two unknowns, write one equation per line:\nx + y = 10\n2x − y = 2")
}

private enum class CalculusTask(val label: String) { DERIVATIVE("Derivative"), INTEGRAL("Integral"), AREA("Integral from a to b") }

@Composable
fun CalculusTool(onInsert: (String) -> Unit, onOpenGraph: (String?) -> Unit) {
    var task by rememberSaveable { mutableStateOf(CalculusTask.DERIVATIVE) }
    var function by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var from by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("0")) }
    var to by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("1")) }

    ChoiceRow(CalculusTask.entries, task, { it.label }, { task = it }, tag = { "calculus_${it.name.lowercase()}" })
    MathsField(function, { function = it }, "f(x) =", Modifier.testTag("calculus_input"), hint = "x² sin(x)")
    SymbolKeys(FUNCTION_KEYS, { function = function.typed(it) })
    if (task == CalculusTask.AREA) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MathsField(from, { from = it }, "a", Modifier.weight(1f))
            MathsField(to, { to = it }, "b", Modifier.weight(1f))
        }
    }
    val text = function.text.trim()
    val result = remember(text, task, from.text, to.text) { if (text.isEmpty()) null else calculus(task, text, from.text, to.text) }
    ResultCard(result, onInsert = { result?.getOrNull()?.let { onInsert("f(x) = $text\n$it") } }) {
        if (task == CalculusTask.AREA) Text("Worked out numerically.", style = MaterialTheme.typography.bodyMedium)
    }
    if (text.isNotEmpty()) TextButton({ onOpenGraph("y = $text") }) { Text("Show graph") }
}

private fun parse(text: String): MathExprNode =
    MathExpressionEvaluator.parseExpression(text.substringAfter('=')).getOrElse { throw NotSupported(it.message ?: "Check $text") }

private fun calculus(task: CalculusTask, function: String, from: String, to: String): Result<String> = runCatching {
    val node = parse(function)
    when (task) {
        CalculusTask.DERIVATIVE -> "f′(x) = " + Calculus.derivativeText(node)
        CalculusTask.INTEGRAL ->
            "∫ f(x) dx = " + (Calculus.antiderivativeText(node) ?: throw NotSupported("This integral has no simple formula here. Try \"from a to b\" for its value.")) + " + C"
        CalculusTask.AREA -> {
            val a = Numbers.evaluate(parse(from)).decimal
            val b = Numbers.evaluate(parse(to)).decimal
            val area = Calculus.integrate(a, b) { x -> MathExpressionEvaluator.evaluateNode(node, x, 0.0, emptyMap()) }
            if (!area.converged) throw NotSupported("The integral doesn't settle on a value between $from and $to. It may be infinite.")
            "∫ from $from to $to = " + Numbers.format(area.value, 8)
        }
    }
}
