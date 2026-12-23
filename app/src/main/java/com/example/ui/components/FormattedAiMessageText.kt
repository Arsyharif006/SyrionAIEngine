package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.BunnyBlack
import com.example.ui.theme.BunnyBorder
import com.example.ui.theme.BunnyBorderBright
import com.example.ui.theme.BunnySurfaceElevated
import com.example.ui.theme.BunnyTextPrimary
import com.example.ui.theme.BunnyTextSecondary
import com.example.ui.theme.BunnyWhite
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SyrionElectricBlue
import com.example.ui.theme.SyrionMidnightAccent

sealed interface AiChatBlock {
    data class Heading(val level: Int, val text: String) : AiChatBlock
    data class Paragraph(val text: String) : AiChatBlock
    data class BulletItem(val marker: String, val text: String, val indentLevel: Int = 0) : AiChatBlock
    data class Quote(val text: String) : AiChatBlock
    data class CodeBlock(val language: String, val code: String) : AiChatBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : AiChatBlock
    data object Divider : AiChatBlock
}

private val HEADING_REGEX = Regex("""^\s*(#{1,6})\s+(.+)$""")
private val BULLET_REGEX = Regex("""^(\s*)[-*•+]\s+(.+)$""")
private val NUMBERED_REGEX = Regex("""^(\s*)(\d+[.)])\s+(.+)$""")
private val QUOTE_REGEX = Regex("""^\s*>\s?(.*)$""")
private val DIVIDER_REGEX = Regex("""^\s*(?:[-*_]\s*){3,}$""")
private val TABLE_SEPARATOR_REGEX = Regex("""^\s*\|?\s*:?-{2,}:?\s*(?:\|\s*:?-{2,}:?\s*)+\|?\s*$""")
private val CODE_FENCE_REGEX = Regex("""^\s*```([A-Za-z0-9_+-]*)\s*$""")
private val STRAY_SLASH_REGEX = Regex("""(?<!:)\s*//\s*""")
private val LINK_REGEX = Regex("""\[([^\]]+)]\((https?://[^)\s]+)\)""")

object AiMarkdownFormatter {

    fun cleanStraySymbols(raw: String): String {
        return raw
            .replace("\r\n", "\n")
            .replace(STRAY_SLASH_REGEX, "\n")
            .trim()
    }

    fun parseBlocks(rawText: String): List<AiChatBlock> {
        val normalized = rawText.replace("\r\n", "\n")
        if (normalized.isBlank()) return emptyList()

        val lines = normalized.lines()
        val blocks = mutableListOf<AiChatBlock>()
        var i = 0

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            if (trimmed.isBlank()) {
                i++
                continue
            }

            // 1. Fenced code block
            val fenceMatch = CODE_FENCE_REGEX.matchEntire(line)
            if (fenceMatch != null) {
                val lang = fenceMatch.groupValues[1].trim()
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    codeLines += lines[i]
                    i++
                }
                if (i < lines.size && lines[i].trim().startsWith("```")) {
                    i++
                }
                blocks += AiChatBlock.CodeBlock(language = lang, code = codeLines.joinToString("\n"))
                continue
            }

            // 2. Markdown table (header row + separator row + 0..N body rows)
            if (isTableRowCandidate(trimmed) &&
                i + 1 < lines.size &&
                TABLE_SEPARATOR_REGEX.matches(lines[i + 1].trim())
            ) {
                val headers = splitTableCells(trimmed)
                i += 2
                val bodyRows = mutableListOf<List<String>>()
                while (i < lines.size) {
                    val rowLine = lines[i].trim()
                    if (!isTableRowCandidate(rowLine) || TABLE_SEPARATOR_REGEX.matches(rowLine)) {
                        break
                    }
                    val parsedCells = splitTableCells(rowLine)
                    if (parsedCells.isNotEmpty()) {
                        bodyRows += normalizeRowWidth(parsedCells, headers.size)
                    }
                    i++
                }
                if (headers.isNotEmpty()) {
                    blocks += AiChatBlock.Table(headers = headers, rows = bodyRows)
                    continue
                }
            }

            // 3. Horizontal divider
            if (DIVIDER_REGEX.matches(trimmed)) {
                blocks += AiChatBlock.Divider
                i++
                continue
            }

            // 4. Heading (#, ##, ###)
            val headingMatch = HEADING_REGEX.matchEntire(line)
            if (headingMatch != null) {
                val level = headingMatch.groupValues[1].length
                val text = headingMatch.groupValues[2].trim().trimEnd('#').trim()
                if (text.isNotBlank()) {
                    blocks += AiChatBlock.Heading(level = level, text = text)
                }
                i++
                continue
            }

            // 5. Blockquote
            val quoteMatch = QUOTE_REGEX.matchEntire(line)
            if (quoteMatch != null) {
                val quoteLines = mutableListOf(quoteMatch.groupValues[1].trim())
                i++
                while (i < lines.size) {
                    val nextQuote = QUOTE_REGEX.matchEntire(lines[i]) ?: break
                    quoteLines += nextQuote.groupValues[1].trim()
                    i++
                }
                blocks += AiChatBlock.Quote(quoteLines.filter { it.isNotBlank() }.joinToString("\n"))
                continue
            }

            // 6. Bullet list
            val bulletMatch = BULLET_REGEX.matchEntire(line)
            if (bulletMatch != null) {
                val indent = (bulletMatch.groupValues[1].length / 2).coerceIn(0, 2)
                blocks += AiChatBlock.BulletItem(
                    marker = "•",
                    text = cleanInlineArtifacts(bulletMatch.groupValues[2].trim()),
                    indentLevel = indent
                )
                i++
                continue
            }

            // 7. Numbered list
            val numberedMatch = NUMBERED_REGEX.matchEntire(line)
            if (numberedMatch != null) {
                val indent = (numberedMatch.groupValues[1].length / 2).coerceIn(0, 2)
                val numMarker = numberedMatch.groupValues[2].replace(")", ".")
                blocks += AiChatBlock.BulletItem(
                    marker = numMarker,
                    text = cleanInlineArtifacts(numberedMatch.groupValues[3].trim()),
                    indentLevel = indent
                )
                i++
                continue
            }

            // 8. Normal paragraph (coalesce consecutive plain lines)
            val paraLines = mutableListOf<String>()
            while (i < lines.size) {
                val cur = lines[i]
                val curTrim = cur.trim()
                if (curTrim.isBlank() ||
                    CODE_FENCE_REGEX.matches(cur) ||
                    DIVIDER_REGEX.matches(curTrim) ||
                    HEADING_REGEX.matches(cur) ||
                    QUOTE_REGEX.matches(cur) ||
                    BULLET_REGEX.matches(cur) ||
                    NUMBERED_REGEX.matches(cur) ||
                    (isTableRowCandidate(curTrim) && i + 1 < lines.size && TABLE_SEPARATOR_REGEX.matches(lines[i + 1].trim()))
                ) {
                    break
                }
                paraLines += cleanInlineArtifacts(curTrim)
                i++
            }
            val joined = paraLines.filter { it.isNotBlank() }.joinToString("\n")
            if (joined.isNotBlank()) {
                blocks += AiChatBlock.Paragraph(joined)
            }
        }
        return blocks
    }

    private fun isTableRowCandidate(trimmedLine: String): Boolean {
        if (!trimmedLine.contains('|')) return false
        val pipeCount = trimmedLine.count { it == '|' }
        return pipeCount >= 2 || (trimmedLine.startsWith('|') && pipeCount >= 1)
    }

    private fun splitTableCells(trimmedLine: String): List<String> {
        val core = trimmedLine.removePrefix("|").removeSuffix("|")
        return core.split('|').map { cleanInlineArtifacts(it.trim()) }
    }

    private fun normalizeRowWidth(cells: List<String>, targetCols: Int): List<String> {
        if (cells.size == targetCols) return cells
        return if (cells.size > targetCols) {
            cells.take(targetCols)
        } else {
            cells + List(targetCols - cells.size) { "" }
        }
    }

    private fun cleanInlineArtifacts(line: String): String {
        val withoutLinks = LINK_REGEX.replace(line) { m -> m.groupValues[1] }
        return cleanStraySymbols(withoutLinks)
    }

    fun buildInlineAnnotatedString(
        raw: String,
        codeBackground: Color,
        codeTextColor: Color
    ): AnnotatedString {
        val text = cleanInlineArtifacts(raw)
        return buildAnnotatedString {
            var idx = 0
            while (idx < text.length) {
                when {
                    text.startsWith("**", idx) || text.startsWith("__", idx) -> {
                        val marker = text.substring(idx, idx + 2)
                        val end = text.indexOf(marker, idx + 2)
                        if (end > idx + 2) {
                            val inner = text.substring(idx + 2, end)
                            pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                            append(inner)
                            pop()
                            idx = end + 2
                        } else {
                            // Unclosed ** during streaming or stray marker: hide raw **
                            idx += 2
                        }
                    }

                    text.startsWith("~~", idx) -> {
                        val end = text.indexOf("~~", idx + 2)
                        if (end > idx + 2) {
                            val inner = text.substring(idx + 2, end)
                            pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
                            append(inner)
                            pop()
                            idx = end + 2
                        } else {
                            idx += 2
                        }
                    }

                    text[idx] == '`' -> {
                        val end = text.indexOf('`', idx + 1)
                        if (end > idx + 1) {
                            val inner = text.substring(idx + 1, end)
                            pushStyle(
                                SpanStyle(
                                    fontFamily = FontFamily.Monospace,
                                    background = codeBackground,
                                    color = codeTextColor,
                                    fontWeight = FontWeight.Medium
                                )
                            )
                            append(" $inner ")
                            pop()
                            idx = end + 1
                        } else {
                            idx += 1
                        }
                    }

                    text[idx] == '*' && (idx + 1 < text.length && !text[idx + 1].isWhitespace()) -> {
                        val end = text.indexOf('*', idx + 1)
                        if (end > idx + 1 && !text[end - 1].isWhitespace()) {
                            val inner = text.substring(idx + 1, end)
                            pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                            append(inner)
                            pop()
                            idx = end + 1
                        } else {
                            idx += 1
                        }
                    }

                    else -> {
                        append(text[idx])
                        idx++
                    }
                }
            }
        }
    }
}

@Composable
fun FormattedAiMessageText(
    text: String,
    textColor: Color = BunnyTextPrimary,
    isUser: Boolean = false,
    modifier: Modifier = Modifier
) {
    val blocks = remember(text, isUser) {
        if (isUser) {
            listOf(AiChatBlock.Paragraph(text))
        } else {
            AiMarkdownFormatter.parseBlocks(text)
        }
    }

    if (blocks.isEmpty()) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = textColor,
            modifier = modifier
        )
        return
    }

    val codeBg = if (isUser) BunnyBlack.copy(alpha = 0.08f) else SyrionMidnightAccent.copy(alpha = 0.65f)
    val codeFg = if (isUser) BunnyBlack else SyrionElectricBlue

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        blocks.forEach { block ->
            when (block) {
                is AiChatBlock.Heading -> {
                    val headingStyle = when (block.level) {
                        1, 2 -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        else -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        text = AiMarkdownFormatter.buildInlineAnnotatedString(block.text, codeBg, codeFg),
                        style = headingStyle,
                        color = if (isUser) textColor else BunnyWhite
                    )
                }

                is AiChatBlock.Paragraph -> {
                    Text(
                        text = AiMarkdownFormatter.buildInlineAnnotatedString(block.text, codeBg, codeFg),
                        style = MaterialTheme.typography.bodyLarge,
                        color = textColor
                    )
                }

                is AiChatBlock.BulletItem -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (block.indentLevel * 12).dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = block.marker,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = if (isUser) textColor else SyrionElectricBlue
                        )
                        Text(
                            text = AiMarkdownFormatter.buildInlineAnnotatedString(block.text, codeBg, codeFg),
                            style = MaterialTheme.typography.bodyLarge,
                            color = textColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                is AiChatBlock.Quote -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(SyrionElectricBlue, RoundedCornerShape(2.dp))
                        )
                        Text(
                            text = AiMarkdownFormatter.buildInlineAnnotatedString(block.text, codeBg, codeFg),
                            style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                            color = BunnyTextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                is AiChatBlock.CodeBlock -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = BunnyBlack.copy(alpha = 0.72f),
                        border = BorderStroke(1.dp, BunnyBorderBright),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (block.language.isNotBlank()) {
                                Text(
                                    text = block.language.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SyrionElectricBlue
                                )
                            }
                            Text(
                                text = block.code,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = JetBrainsMonoFamily,
                                    lineHeight = 18.sp
                                ),
                                color = BunnyWhite,
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            )
                        }
                    }
                }

                is AiChatBlock.Table -> {
                    AiMarkdownTable(
                        headers = block.headers,
                        rows = block.rows,
                        codeBg = codeBg,
                        codeFg = codeFg
                    )
                }

                AiChatBlock.Divider -> {
                    HorizontalDivider(
                        color = BunnyBorderBright.copy(alpha = 0.7f),
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AiMarkdownTable(
    headers: List<String>,
    rows: List<List<String>>,
    codeBg: Color,
    codeFg: Color
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = BunnyBlack.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, BunnyBorderBright),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            // Header row
            Row(
                modifier = Modifier
                    .background(SyrionMidnightAccent.copy(alpha = 0.65f))
                    .padding(vertical = 2.dp)
            ) {
                headers.forEach { header ->
                    Text(
                        text = AiMarkdownFormatter.buildInlineAnnotatedString(header, codeBg, codeFg),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = BunnyWhite,
                        modifier = Modifier
                            .widthIn(min = 90.dp, max = 180.dp)
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }
            }
            HorizontalDivider(color = BunnyBorderBright)
            // Body rows
            rows.forEachIndexed { rowIdx, row ->
                val bg = if (rowIdx % 2 == 1) BunnySurfaceElevated.copy(alpha = 0.45f) else Color.Transparent
                Row(modifier = Modifier.background(bg)) {
                    row.forEach { cell ->
                        Text(
                            text = AiMarkdownFormatter.buildInlineAnnotatedString(cell, codeBg, codeFg),
                            style = MaterialTheme.typography.bodySmall,
                            color = BunnyTextPrimary,
                            modifier = Modifier
                                .widthIn(min = 90.dp, max = 180.dp)
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }
                if (rowIdx < rows.lastIndex) {
                    HorizontalDivider(color = BunnyBorder.copy(alpha = 0.6f))
                }
            }
        }
    }
}
