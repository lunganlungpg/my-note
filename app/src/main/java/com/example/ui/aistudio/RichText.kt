package com.example.ui.aistudio

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

private val HEADING = Regex("^#{1,6}\\s+(.*)$")
private val BULLET = Regex("^(\\s*)[*•-]\\s+(.*)$")
private val INLINE = Regex("\\*\\*(.+?)\\*\\*|`([^`]+)`|\\$\\$?([^$]+)\\$\\$?")

/** Models are asked for plain text, but many still send some Markdown. This shows it properly instead of as symbols. */
fun richText(text: String): AnnotatedString = buildAnnotatedString {
    var code = false
    val lines = text.trim().lines()
    lines.forEachIndexed { i, line ->
        if (line.trimStart().startsWith("```")) {
            code = !code
            return@forEachIndexed
        }
        if (code) {
            withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(line) }
        } else {
            val heading = HEADING.find(line)
            val bullet = BULLET.find(line)
            when {
                heading != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(heading.groupValues[1].replace("**", "")) }
                bullet != null -> { append(bullet.groupValues[1]); append("•  "); inline(bullet.groupValues[2]) }
                line.trim().matches(Regex("[-*_]{3,}")) -> Unit
                else -> inline(line)
            }
        }
        if (i < lines.lastIndex) append('\n')
    }
}

private fun AnnotatedString.Builder.inline(line: String) {
    var from = 0
    for (match in INLINE.findAll(line)) {
        append(line.substring(from, match.range.first))
        val (bold, mono, maths) = match.destructured
        when {
            bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(bold) }
            mono.isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(mono) }
            // "costs $5 and $6" is money, not a formula
            maths.first().isWhitespace() || maths.last().isWhitespace() || maths.first().isDigit() && ' ' in maths -> append(match.value)
            else -> append(maths)
        }
        from = match.range.last + 1
    }
    append(line.substring(from))
}
