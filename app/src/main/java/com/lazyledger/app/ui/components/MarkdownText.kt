package com.lazyledger.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lazyledger.app.ui.theme.IndigoAccent
import com.lazyledger.app.ui.theme.IndigoContainer
import com.lazyledger.app.ui.theme.InkPrimary
import com.lazyledger.app.ui.theme.InkSecondary
import com.lazyledger.app.ui.theme.MatchaPrimary
import com.lazyledger.app.ui.theme.SubtleDivider
import com.lazyledger.app.ui.theme.tabular

/**
 * Lightweight native Jetpack Compose Markdown renderer styled for Japanese kakeibo cards.
 * Supports headings (#..###), bullet & numbered lists with proper hanging indents,
 * blockquotes, horizontal rules, **bold**, *italic*, and `inline code`.
 */
@Composable
fun KakeiboMarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    baseStyle: TextStyle = MaterialTheme.typography.bodyMedium.tabular(),
    textColor: Color = InkPrimary,
    maxBlocks: Int = Int.MAX_VALUE
) {
    val lines = remember(markdown) { markdown.replace("\r\n", "\n").lines() }
    val renderedBlocks = remember(lines, maxBlocks) {
        lines.take(if (maxBlocks == Int.MAX_VALUE) lines.size else maxBlocks)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        renderedBlocks.forEach { rawLine ->
            val trimmed = rawLine.trim()
            when {
                trimmed.isEmpty() -> {
                    Spacer(modifier = Modifier.height(3.dp))
                }

                trimmed == "---" || trimmed == "***" || trimmed == "___" -> {
                    HorizontalDivider(
                        color = SubtleDivider,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }

                trimmed.startsWith("### ") -> {
                    Text(
                        text = parseInlineMarkdown(trimmed.removePrefix("### ").trim()),
                        style = MaterialTheme.typography.titleMedium.tabular(),
                        fontWeight = FontWeight.SemiBold,
                        color = IndigoAccent
                    )
                }

                trimmed.startsWith("## ") || trimmed.startsWith("# ") -> {
                    val content = trimmed.replaceFirst(Regex("^#{1,2}\\s+"), "")
                    Text(
                        text = parseInlineMarkdown(content),
                        style = MaterialTheme.typography.titleMedium.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = textColor
                    )
                }

                trimmed.startsWith("> ") -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(18.dp)
                                .background(MatchaPrimary.copy(alpha = 0.65f))
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = parseInlineMarkdown(trimmed.removePrefix("> ").trim()),
                            style = baseStyle,
                            color = InkSecondary
                        )
                    }
                }

                trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> {
                    val content = trimmed.drop(2).trim()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 7.dp, start = 2.dp, end = 8.dp)
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(MatchaPrimary)
                        )
                        Text(
                            text = parseInlineMarkdown(content),
                            style = baseStyle,
                            color = textColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                numberedListRegex.containsMatchIn(trimmed) -> {
                    val match = numberedListRegex.find(trimmed)!!
                    val numPrefix = match.groupValues[1]
                    val content = match.groupValues[2]
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "$numPrefix.",
                            style = baseStyle.copy(fontWeight = FontWeight.SemiBold),
                            color = MatchaPrimary,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                        Text(
                            text = parseInlineMarkdown(content),
                            style = baseStyle,
                            color = textColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                else -> {
                    Text(
                        text = parseInlineMarkdown(trimmed),
                        style = baseStyle,
                        color = textColor,
                        overflow = TextOverflow.Clip
                    )
                }
            }
        }
    }
}

private val numberedListRegex = Regex("""^(\d+)\.\s+(.*)$""")
private val inlineTokenRegex = Regex("""\*\*(.+?)\*\*|`([^`]+)`|\*([^*]+)\*""")

internal fun parseInlineMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    for (match in inlineTokenRegex.findAll(text)) {
        if (match.range.first > cursor) {
            append(text.substring(cursor, match.range.first))
        }
        val bold = match.groups[1]?.value
        val code = match.groups[2]?.value
        val italic = match.groups[3]?.value
        when {
            bold != null -> {
                pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = InkPrimary))
                append(bold)
                pop()
            }

            code != null -> {
                pushStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        color = IndigoAccent,
                        background = IndigoContainer
                    )
                )
                append(" $code ")
                pop()
            }

            italic != null -> {
                pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                append(italic)
                pop()
            }
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) {
        append(text.substring(cursor))
    }
}

object MarkdownSanitizer {
    /** Strips markdown syntax for plain-text surfaces like Android notification bar alerts. */
    fun toPlainText(markdown: String): String =
        markdown
            .replace(Regex("""(?m)^#{1,6}\s+"""), "")
            .replace(Regex("""(?m)^>\s+"""), "")
            .replace(Regex("""(?m)^[-*]\s+"""), "• ")
            .replace(Regex("""\*\*(.+?)\*\*"""), "$1")
            .replace(Regex("""`([^`]+)`"""), "$1")
            .replace(Regex("""\*([^*]+)\*"""), "$1")
            .trim()
}
