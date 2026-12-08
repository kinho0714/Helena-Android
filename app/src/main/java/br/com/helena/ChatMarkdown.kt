package br.com.helena

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import org.commonmark.node.*
import org.commonmark.parser.Parser

private val markdownParser = Parser.builder().build()

@Composable
internal fun ChatMarkdown(source: String) {
    val accent = MaterialTheme.colorScheme.primary
    val codeBackground = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .5f)
    val text = remember(source, accent, codeBackground) {
        renderChatMarkdown(source, accent, codeBackground)
    }
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

internal fun renderChatMarkdown(source: String, accent: Color, codeBackground: Color): AnnotatedString {
    val codeStyle = SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground)
    return buildAnnotatedString {
        fun render(node: Node, listDepth: Int = 0) {
            fun children(depth: Int = listDepth) {
                var child = node.firstChild
                while (child != null) {
                    render(child, depth)
                    child = child.next
                }
            }

            when (node) {
                is org.commonmark.node.Text -> append(node.literal)
                is StrongEmphasis -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { children() }
                is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { children() }
                is Code -> withStyle(codeStyle) { append(node.literal) }
                is FencedCodeBlock -> {
                    withStyle(codeStyle) { append(node.literal.trimEnd('\n')) }
                    if (node.next != null) append("\n\n")
                }
                is IndentedCodeBlock -> {
                    withStyle(codeStyle) { append(node.literal.trimEnd('\n')) }
                    if (node.next != null) append("\n\n")
                }
                is Heading -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = if (node.level <= 2) 1.24.em else 1.12.em)) {
                        children()
                    }
                    if (node.next != null) append("\n\n")
                }
                is Link -> {
                    withStyle(SpanStyle(color = accent, textDecoration = TextDecoration.Underline)) { children() }
                    val label = (node.firstChild as? org.commonmark.node.Text)?.literal
                    if (node.destination.startsWith("https://") && label != node.destination) {
                        append(" (${node.destination})")
                    }
                }
                is Image -> children()
                is Paragraph -> {
                    children()
                    if (node.next != null) append(if (node.parent is ListItem) "\n" else "\n\n")
                }
                is SoftLineBreak, is HardLineBreak -> append("\n")
                is ThematicBreak -> append(if (node.next == null) "—" else "—\n\n")
                is BlockQuote -> {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { children() }
                    if (node.next != null) append("\n\n")
                }
                is BulletList, is OrderedList -> {
                    var child = node.firstChild
                    var number = (node as? OrderedList)?.markerStartNumber ?: 1
                    while (child != null) {
                        append("  ".repeat(listDepth))
                        append(if (node is OrderedList) "${number++}. " else "• ")
                        render(child, listDepth + 1)
                        child = child.next
                        if (child != null) append("\n")
                    }
                    if (node.next != null) append("\n\n")
                }
                is HtmlInline -> append(node.literal)
                is HtmlBlock -> {
                    append(node.literal.trimEnd('\n'))
                    if (node.next != null) append("\n\n")
                }
                else -> children()
            }
        }
        render(markdownParser.parse(source))
    }
}
