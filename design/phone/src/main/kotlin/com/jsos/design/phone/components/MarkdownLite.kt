package com.jsos.design.phone.components

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle

/**
 * Small, deterministic markdown subset for assistant replies: headings, bullets, bold, italic,
 * inline code, fenced code and pipe tables (mono). Everything else stays literal text.
 */
object MarkdownLite {
    fun render(
        text: String,
        mono: FontFamily = FontFamily.Monospace,
    ): AnnotatedString =
        buildAnnotatedString {
            var inFence = false
            text.lines().forEachIndexed { index, rawLine ->
                if (index > 0) append('\n')
                val line = rawLine.trimEnd()
                when {
                    line.trimStart().startsWith("```") -> {
                        inFence = !inFence
                        val info = line.trimStart().removePrefix("```").trim()
                        if (info.isNotEmpty()) {
                            withStyle(
                                SpanStyle(fontFamily = mono, fontWeight = FontWeight.Medium),
                            ) { append(info) }
                        }
                    }
                    inFence || isTableRow(line) -> withStyle(SpanStyle(fontFamily = mono)) { append(line) }
                    HEADING.matches(line) -> {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                            appendInline(line.trimStart().dropWhile { it == '#' }.trim(), mono)
                        }
                    }
                    RULE.matches(line) -> append("———")
                    BULLET.matches(line) -> {
                        val indent = line.takeWhile { it == ' ' }
                        append(indent)
                        append("• ")
                        appendInline(line.trimStart().drop(2), mono)
                    }
                    else -> appendInline(line, mono)
                }
            }
        }

    /** One-line plain text for previews: markup removed, whitespace collapsed. */
    fun plainText(text: String): String =
        render(text)
            .text
            .replace('\n', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun AnnotatedString.Builder.appendInline(
        line: String,
        mono: FontFamily,
    ) {
        var i = 0
        while (i < line.length) {
            val bold = if (line.startsWith("**", i)) line.indexOf("**", i + 2) else -1
            val code = if (line[i] == '`') line.indexOf('`', i + 1) else -1
            val strike = if (line.startsWith("~~", i)) line.indexOf("~~", i + 2) else -1
            val italic = if (line[i] == '_' && isWordStart(line, i)) line.indexOf('_', i + 1) else -1
            when {
                bold > i + 2 -> {
                    withStyle(
                        SpanStyle(fontWeight = FontWeight.SemiBold),
                    ) { appendInline(line.substring(i + 2, bold), mono) }
                    i = bold + 2
                }
                code > i + 1 -> {
                    withStyle(SpanStyle(fontFamily = mono)) { append(line.substring(i + 1, code)) }
                    i = code + 1
                }
                strike > i + 2 -> {
                    withStyle(
                        SpanStyle(textDecoration = TextDecoration.LineThrough),
                    ) { append(line.substring(i + 2, strike)) }
                    i = strike + 2
                }
                italic > i + 1 && isWordEnd(line, italic) -> {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(line.substring(i + 1, italic)) }
                    i = italic + 1
                }
                else -> {
                    append(line[i])
                    i++
                }
            }
        }
    }

    private fun isTableRow(line: String): Boolean {
        val t = line.trim()
        return t.length > 2 && t.startsWith("|") && t.endsWith("|")
    }

    private fun isWordStart(
        line: String,
        index: Int,
    ): Boolean = index == 0 || !line[index - 1].isLetterOrDigit()

    private fun isWordEnd(
        line: String,
        index: Int,
    ): Boolean = index == line.length - 1 || !line[index + 1].isLetterOrDigit()

    private val HEADING = Regex("^\\s*#{1,6}\\s+.*")
    private val BULLET = Regex("^\\s*[-*]\\s+.*")
    private val RULE = Regex("^\\s*(-{3,}|\\*{3,}|_{3,})\\s*$")
}
