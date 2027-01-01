package app.noskel.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import app.noskel.R

/** The Markdown that models write: headings, lists, quotes, code, tables and rules. Anything else stays as text. */
sealed interface Block {
    data class Paragraph(val text: String) : Block
    data class Heading(val level: Int, val text: String) : Block
    data class Item(val mark: String, val depth: Int, val text: String) : Block
    data class Quote(val text: String) : Block
    data class Code(val language: String, val text: String) : Block
    data class Table(val rows: List<List<String>>) : Block
    data object Rule : Block
}

private val HEADING = Regex("^(#{1,6})\\s+(.*)")
private val ITEM = Regex("^(\\s*)([-*+]|\\d{1,3}[.)])\\s+(.*)")
private val RULE = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")
private val DIVIDER = Regex("^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?\\s*$")

fun blocks(source: String): List<Block> {
    val out = mutableListOf<Block>()
    val lines = source.lines()
    val text = StringBuilder()
    fun flush() { if (text.isNotBlank()) out += Block.Paragraph(text.toString().trim()); text.clear() }
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val fence = line.trimStart().takeIf { it.startsWith("```") }
        when {
            fence != null -> {
                flush()
                val code = mutableListOf<String>()
                while (++i < lines.size && !lines[i].trimStart().startsWith("```")) code += lines[i]
                out += Block.Code(fence.drop(3).trim(), code.joinToString("\n"))
            }
            line.isBlank() -> flush()
            RULE.matches(line) -> { flush(); out += Block.Rule }
            HEADING.matches(line) -> { flush(); HEADING.find(line)!!.let { out += Block.Heading(it.groupValues[1].length, it.groupValues[2].trimEnd('#', ' ')) } }
            line.contains('|') && i + 1 < lines.size && DIVIDER.matches(lines[i + 1]) && lines[i + 1].contains('|') -> {
                flush()
                fun cells(s: String) = s.trim().removePrefix("|").removeSuffix("|").split("|").map { it.trim() }
                val rows = mutableListOf(cells(line))
                i++
                while (i + 1 < lines.size && lines[i + 1].contains('|')) rows += cells(lines[++i])
                out += Block.Table(rows)
            }
            line.startsWith(">") -> {
                flush()
                val quote = mutableListOf(line.drop(1).trim())
                while (i + 1 < lines.size && lines[i + 1].startsWith(">")) quote += lines[++i].drop(1).trim()
                out += Block.Quote(quote.joinToString("\n"))
            }
            ITEM.matches(line) -> { flush(); ITEM.find(line)!!.let { out += Block.Item(it.groupValues[2], it.groupValues[1].length / 2, it.groupValues[3]) } }
            out.lastOrNull() is Block.Item && text.isEmpty() && line.startsWith("  ") -> out[out.lastIndex] = (out.last() as Block.Item).let { it.copy(text = it.text + "\n" + line.trim()) }
            else -> text.append(line).append('\n')
        }
        i++
    }
    flush()
    return out
}

private val INLINE = Regex("`([^`]+)`|\\*\\*(.+?)\\*\\*|__(.+?)__|(?<![*\\w])\\*(?!\\s)([^*\\n]+?)\\*(?!\\w)|~~(.+?)~~|\\[([^\\]]+)]\\((https?://[^)\\s]+)\\)")

fun inline(text: String): AnnotatedString = buildAnnotatedString { spans(text) }

private fun AnnotatedString.Builder.spans(text: String) {
    var at = 0
    for (m in INLINE.findAll(text)) {
        append(text.substring(at, m.range.first))
        val g = m.groupValues
        when {
            g[1].isNotEmpty() -> withStyle(SpanStyle(fontFamily = Mono, fontSize = 15.sp, background = Raised)) { append(g[1]) }
            g[2].isNotEmpty() || g[3].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight(600))) { spans(g[2] + g[3]) }
            g[4].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { spans(g[4]) }
            g[5].isNotEmpty() -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { spans(g[5]) }
            else -> withLink(LinkAnnotation.Url(g[7], TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline)))) { append(g[6]) }
        }
        at = m.range.last + 1
    }
    append(text.substring(at))
}

@Composable
fun Markdown(source: String, modifier: Modifier = Modifier) = Column(modifier, Arrangement.spacedBy(14.dp)) {
    for (b in remember(source) { blocks(source) }) when (b) {
        is Block.Paragraph -> Text(inline(b.text), style = Body)
        is Block.Heading -> Text(inline(b.text), Modifier.padding(top = 4.dp), style = if (b.level <= 2) Heading else type(17.sp, 25.sp, 600))
        is Block.Item -> Row(Modifier.padding(start = (b.depth * 18).dp)) {
            T(if (b.mark[0].isDigit()) b.mark else "•", Modifier.width(if (b.mark[0].isDigit()) 28.dp else 18.dp), color = Dim)
            Text(inline(b.text), style = Body)
        }
        is Block.Quote -> Text(inline(b.text), Modifier.clip(RoundedCornerShape(14.dp)).background(Surface).padding(16.dp, 12.dp), style = Body, color = Dim)
        is Block.Rule -> HorizontalDivider(color = Line)
        is Block.Code -> Code(b)
        is Block.Table -> Column(Modifier.horizontalScroll(rememberScrollState())) {
            b.rows.forEachIndexed { r, row ->
                Row { row.forEach { Text(inline(it), Modifier.width(140.dp).padding(end = 14.dp, top = 8.dp, bottom = 8.dp), style = if (r == 0) type(15.sp, 21.sp, 600) else Small) } }
                HorizontalDivider(Modifier.width((140 * row.size).dp), color = Line)
            }
        }
    }
}

@Composable
private fun Code(b: Block.Code) {
    val clipboard = LocalClipboardManager.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface)) {
        Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            T(b.language, style = Small, color = Dim)
            Glyphed(Icons.Copy, stringResource(R.string.copy), size = 17.dp, box = 44.dp, color = Dim) { clipboard.setText(AnnotatedString(b.text)) }
        }
        Box(Modifier.horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            Text(b.text, style = type(14.sp, 21.sp).copy(fontFamily = Mono, letterSpacing = 0.sp), softWrap = false)
        }
    }
}
