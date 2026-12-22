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
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableHead
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.*
import org.commonmark.parser.Parser

private val markdownParser = Parser.builder().extensions(listOf(TablesExtension.create())).build()

private fun plainText(node: Node): String = buildString {
    fun walk(current: Node) {
        when (current) {
            is org.commonmark.node.Text -> append(current.literal)
            is Code -> append(current.literal)
            is SoftLineBreak, is HardLineBreak -> append(' ')
            else -> {
                var child = current.firstChild
                while (child != null) { walk(child); child = child.next }
            }
        }
    }
    walk(node)
}.trim()

/** Linhas de uma tabela GFM: a primeira é o cabeçalho quando houver. */
internal fun markdownTableRows(table: Node): List<Pair<Boolean, List<String>>> {
    val rows = mutableListOf<Pair<Boolean, List<String>>>()
    var section = table.firstChild
    while (section != null) {
        var row = section.firstChild
        while (row != null) {
            if (row is TableRow) {
                val cells = mutableListOf<String>()
                var cell = row.firstChild
                while (cell != null) {
                    if (cell is TableCell) cells += plainText(cell)
                    cell = cell.next
                }
                rows += (section is TableHead) to cells
            }
            row = row.next
        }
        section = section.next
    }
    return rows
}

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
                is TableBlock -> {
                    val rows = markdownTableRows(node)
                    val columns = rows.maxOfOrNull { it.second.size } ?: 0
                    val widths = (0 until columns).map { column ->
                        rows.maxOf { (it.second.getOrNull(column) ?: "").length }.coerceAtMost(28)
                    }
                    rows.forEachIndexed { index, (header, cells) ->
                        val line = (0 until columns).joinToString(" │ ") { column ->
                            val value = cells.getOrNull(column) ?: ""
                            val clipped = if (value.length > 28) value.take(27) + "…" else value
                            clipped.padEnd(widths[column])
                        }.trimEnd()
                        withStyle(SpanStyle(fontFamily = FontFamily.Monospace,
                            fontWeight = if (header) FontWeight.Bold else null)) { append(line) }
                        if (index < rows.lastIndex) append("\n")
                        if (header && rows.getOrNull(index + 1)?.first == false) {
                            withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) {
                                append(widths.joinToString("─┼─") { "─".repeat(it) })
                            }
                            append("\n")
                        }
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
