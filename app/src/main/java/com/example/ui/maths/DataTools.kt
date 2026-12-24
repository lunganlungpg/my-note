package com.example.ui.maths

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.maths.ComputedValue
import com.example.maths.Matrix
import com.example.maths.NotSupported
import com.example.maths.Rational
import com.example.maths.StatReport
import com.example.maths.Statistics
import com.example.ui.components.AppIcons
import com.example.ui.components.ChipRow
import com.example.ui.components.ToolButton
import com.example.ui.theme.JetBrainsMono

private enum class MatrixTask(val label: String, val needsTwo: Boolean = false) {
    DETERMINANT("Determinant"), INVERSE("Inverse"), MULTIPLY("A × B", true), ADD("A + B", true), SUBTRACT("A − B", true),
    TRANSPOSE("Transpose"), REDUCE("Row reduce"), RANK("Rank"), EIGENVALUES("Eigenvalues"), SQUARE("A²"),
}

private const val MAX_SIDE = 6

private fun blankCells(rows: Int, columns: Int): List<List<String>> = List(rows) { List(columns) { "" } }

private fun List<List<String>>.resized(rows: Int, columns: Int): List<List<String>> =
    List(rows) { r -> List(columns) { c -> getOrNull(r)?.getOrNull(c).orEmpty() } }

private fun Matrix.lines(): String {
    val cells = toText()
    val widths = cells[0].indices.map { c -> cells.maxOf { it[c].length } }
    return cells.joinToString("\n") { row -> row.mapIndexed { c, text -> text.padStart(widths[c]) }.joinToString("  ", "[ ", " ]") }
}

private fun Rational.shown() = ComputedValue(this, toDouble()).display()

@Composable
fun MatrixTool(onInsert: (String) -> Unit) {
    var task by rememberSaveable { mutableStateOf(MatrixTask.DETERMINANT) }
    var a by rememberSaveable { mutableStateOf(blankCells(2, 2)) }
    var b by rememberSaveable { mutableStateOf(blankCells(2, 2)) }
    ChipRow(MatrixTask.entries, task, { it.label }, { task = it }, tag = { "matrix_${it.name.lowercase()}" }, inset = PANEL_EDGE)
    MatrixInput("A", a) { a = it }
    if (task.needsTwo) MatrixInput("B", b) { b = it }

    val empty = a.all { row -> row.all { it.isBlank() } }
    val result = remember(task, a, b) {
        if (empty) null else runCatching {
            val first = Matrix.parse(a)
            when (task) {
                MatrixTask.DETERMINANT -> "det A = " + first.determinant().shown()
                MatrixTask.INVERSE -> first.inverse().lines()
                MatrixTask.MULTIPLY -> (first * Matrix.parse(b)).lines()
                MatrixTask.ADD -> (first + Matrix.parse(b)).lines()
                MatrixTask.SUBTRACT -> (first - Matrix.parse(b)).lines()
                MatrixTask.TRANSPOSE -> first.transposed().lines()
                MatrixTask.REDUCE -> first.rref().matrix.lines()
                MatrixTask.RANK -> "rank A = " + first.rank()
                MatrixTask.EIGENVALUES -> "λ = " + first.eigenvalues().joinToString(",  ")
                MatrixTask.SQUARE -> first.power(2).lines()
            }
        }
    }
    MonoResult(result, onInsert)
}

/** Columns only line up in a fixed-width font. */
@Composable
private fun MonoResult(result: Result<String>?, onInsert: (String) -> Unit) {
    val text = result?.getOrNull()
    if (text == null || '\n' !in text) {
        ResultCard(result, onInsert = { text?.let(onInsert) })
        return
    }
    ResultCard(Result.success("Result"), copy = text, onInsert = { onInsert(text) }, isTable = true) {
        Text(
            withMinus(text), style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMono), color = MaterialTheme.colorScheme.primary, softWrap = false,
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        )
    }
}

@Composable
private fun MatrixInput(name: String, cells: List<List<String>>, onChange: (List<List<String>>) -> Unit) {
    val rows = cells.size
    val columns = cells[0].size
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.width(28.dp))
        Stepper("rows", rows) { onChange(cells.resized(it, columns)) }
        Stepper("columns", columns) { onChange(cells.resized(rows, it)) }
    }
    Column(Modifier.horizontalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (r in 0 until rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (c in 0 until columns) {
                    Cell(cells[r][c], "$name row ${r + 1} column ${c + 1}", "cell_${name}_${r}_$c") { text ->
                        onChange(cells.mapIndexed { i, row -> if (i != r) row else row.mapIndexed { j, old -> if (j == c) text else old } })
                    }
                }
            }
        }
    }
}

@Composable
private fun Stepper(what: String, value: Int, onChange: (Int) -> Unit) {
    ToolButton(AppIcons.Minus, "Fewer $what", { onChange(value - 1) }, enabled = value > 1, size = 42.dp, iconSize = 20.dp)
    Text("$value $what", style = MaterialTheme.typography.labelLarge)
    ToolButton(AppIcons.Plus, "More $what", { onChange(value + 1) }, enabled = value < MAX_SIDE, size = 42.dp, iconSize = 20.dp)
}

@Composable
private fun Cell(text: String, label: String, tag: String, onChange: (String) -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(12.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.width(64.dp).height(46.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.6.dp, if (focused) MaterialTheme.colorScheme.primary else Color.Transparent, shape).padding(horizontal = 6.dp),
    ) {
        if (text.isEmpty()) Text("0", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f))
        BasicTextField(
            text, { onChange(it.take(14)) }, singleLine = true, interactionSource = source,
            textStyle = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            // Fractions and minus signs are allowed, which the plain number keyboard can't type on every phone
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label }.testTag(tag),
        )
    }
}

private enum class StatTask(val label: String, val first: String, val second: String? = null, val help: String) {
    SUMMARY("Summary", "Numbers", help = "Mean, spread, quartiles and a confidence interval."),
    ONE_SAMPLE("One mean", "Numbers", "Expected mean", "One-sample t-test: does the average differ from an expected value?"),
    TWO_SAMPLES("Two groups", "Group 1", "Group 2", "Welch's t-test: do two separate groups differ? Equal variances are not assumed."),
    PAIRED("Before and after", "Before", "After", "Paired t-test: the same people or items measured twice, in the same order."),
    ANOVA("Several groups", "One group per line", help = "One-way ANOVA: is any group's average different?"),
    REGRESSION("Line of best fit", "x values", "y values", "Least-squares regression, with the slope tested against zero."),
    CHI_SQUARE("Table of counts", "One row per line", help = "Chi-square test: are the rows and columns related?"),
}

@Composable
fun StatisticsTool(onInsert: (String) -> Unit) {
    var task by rememberSaveable { mutableStateOf(StatTask.SUMMARY) }
    var first by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var second by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    ChipRow(StatTask.entries, task, { it.label }, { task = it }, tag = { "stat_${it.name.lowercase()}" }, inset = PANEL_EDGE)
    Hint(task.help)
    val table = task == StatTask.ANOVA || task == StatTask.CHI_SQUARE
    MathsField(first, { first = it }, task.first, Modifier.testTag("stat_first"), hint = if (table) "12 15 11\n9 14 10" else "12.1, 11.8, 12.6", lines = if (table) 3 else 2)
    task.second?.let { label ->
        MathsField(second, { second = it }, label, Modifier.testTag("stat_second"), lines = if (task == StatTask.ONE_SAMPLE) 1 else 2)
    }
    val report = remember(task, first.text, second.text) {
        val ready = first.text.isNotBlank() && (task.second == null || second.text.isNotBlank())
        if (ready) runCatching { statistics(task, first.text, second.text) } else null
    }
    val summary = report?.getOrNull()?.let { r -> r.headline ?: r.lines.take(4).joinToString("\n") { "${it.label}: ${it.value}" } }
    ResultCard(
        report?.map { it.title },
        copy = report?.getOrNull()?.let { r -> (listOf(r.title) + r.lines.map { "${it.label}: ${it.value}" } + listOfNotNull(r.headline)).joinToString("\n") },
        onInsert = { report?.getOrNull()?.let { onInsert("${it.title}\n$summary") } }, isTable = true,
    ) {
        report?.getOrNull()?.let { r ->
            r.headline?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            for (line in r.lines) {
                HorizontalDivider(thickness = 0.8.dp, color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(line.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Text(withMinus(line.value), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.End)
                }
            }
        }
    }
}

private fun statistics(task: StatTask, first: String, second: String): StatReport {
    fun rows() = first.lines().filter { it.isNotBlank() }.map(Statistics::parseNumbers)
    val x = if (task == StatTask.ANOVA || task == StatTask.CHI_SQUARE) emptyList() else Statistics.parseNumbers(first)
    return when (task) {
        StatTask.SUMMARY -> Statistics.describe(x)
        StatTask.ONE_SAMPLE -> Statistics.oneSampleT(x, Statistics.parseNumbers(second).singleOrNull() ?: throw NotSupported("Type one expected value"))
        StatTask.TWO_SAMPLES -> Statistics.welchT(x, Statistics.parseNumbers(second))
        StatTask.PAIRED -> Statistics.pairedT(x, Statistics.parseNumbers(second))
        StatTask.ANOVA -> Statistics.anova(rows())
        StatTask.REGRESSION -> Statistics.regression(x, Statistics.parseNumbers(second))
        StatTask.CHI_SQUARE -> Statistics.chiSquare(rows())
    }
}
