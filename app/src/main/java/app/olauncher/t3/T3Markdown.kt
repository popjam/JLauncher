package app.olauncher.t3

/**
 * The Markdown T3 sends (summaries, quiz text, approvals), read into blocks the phone draws ([app.olauncher.ui.t3ui.MarkdownView])
 * or flattened to plain text ([plain]). Pure Kotlin, no Android, so it is unit tested. It reads what agents write, not all of
 * CommonMark: headings, paragraphs (a single newline stays a line break), lists (nested by indent, numbered, task boxes),
 * fenced code, tables, quotes, rules; inline bold, italic, strike, code, links, autolinks and bare URLs. Anything it doesn't
 * know stays as typed.
 */
object T3Markdown {

    enum class Kind { BOLD, ITALIC, STRIKE, CODE, LINK, IMAGE }

    /** A style over [start, end) of an [MdText]'s text; [url] for links */
    data class Style(val start: Int, val end: Int, val kind: Kind, val url: String? = null)

    /** Text with its marks taken out and kept as [styles] */
    data class MdText(val text: String, val styles: List<Style> = emptyList())

    enum class Align { LEFT, CENTER, RIGHT }

    /** One list row: [depth] 0 for the outer list; [marker] is "•", "3." or a task box "☐"/"☑" */
    data class Item(val depth: Int, val marker: String, val text: MdText)

    sealed class Block {
        data class Paragraph(val text: MdText) : Block()
        data class Heading(val level: Int, val text: MdText) : Block()
        data class ListBlock(val items: List<Item>) : Block()
        data class Code(val language: String?, val text: String) : Block()
        data class Table(val header: List<MdText>, val align: List<Align>, val rows: List<List<MdText>>) : Block() {
            val columns get() = header.size
        }
        data class Quote(val text: MdText) : Block()
        object Rule : Block() {
            override fun toString() = "Rule"
        }
    }

    private val FENCE = Regex("^ {0,3}(`{3,}|~{3,})\\s*([^`\\s]*).*$")
    private val HEADING = Regex("^ {0,3}(#{1,6})(?:\\s+(.*?))?\\s*#*\\s*$")
    private val RULE = Regex("^ {0,3}(?:(?:\\*\\s*){3,}|(?:-\\s*){3,}|(?:_\\s*){3,})$")
    private val ITEM = Regex("^(\\s*)([-*+]|\\d{1,9}[.)])\\s+(.*)$")
    private val TASK = Regex("^\\[([ xX])]\\s+(.*)$")
    private val QUOTE = Regex("^ {0,3}>\\s?(.*)$")
    private val DELIMITER = Regex("^\\s*\\|?\\s*:?-+:?\\s*(\\|\\s*:?-+:?\\s*)*\\|?\\s*$")

    /** [source] as blocks, in order */
    fun parse(source: String): List<Block> {
        val lines = source.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val blocks = ArrayList<Block>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.isBlank()) { i++; continue }

            val fence = FENCE.matchEntire(line)
            if (fence != null) {
                val mark = fence.groupValues[1]
                val body = ArrayList<String>()
                i++
                while (i < lines.size && !lines[i].trim().let { it.length >= mark.length && it.all { c -> c == mark[0] } }) {
                    body += lines[i]
                    i++
                }
                i++ // the closing fence (or the end)
                blocks += Block.Code(fence.groupValues[2].takeIf { it.isNotEmpty() }, body.joinToString("\n"))
                continue
            }

            val heading = HEADING.matchEntire(line)
            if (heading != null) {
                blocks += Block.Heading(heading.groupValues[1].length, inline(heading.groupValues[2]))
                i++
                continue
            }

            if (RULE.matches(line)) { blocks += Block.Rule; i++; continue }

            if (isTableStart(lines, i)) {
                val header = cells(line)
                val align = cells(lines[i + 1]).map { c ->
                    val t = c.trim()
                    when {
                        t.startsWith(':') && t.endsWith(':') -> Align.CENTER
                        t.endsWith(':') -> Align.RIGHT
                        else -> Align.LEFT
                    }
                }
                val width = header.size
                i += 2
                val rows = ArrayList<List<MdText>>()
                while (i < lines.size && lines[i].isNotBlank() && lines[i].contains('|')) {
                    val r = cells(lines[i]).map { inline(it) }
                    rows += List(width) { r.getOrElse(it) { MdText("") } }
                    i++
                }
                blocks += Block.Table(header.map { inline(it) }, List(width) { align.getOrElse(it) { Align.LEFT } }, rows)
                continue
            }

            if (QUOTE.matches(line)) {
                val body = ArrayList<String>()
                while (i < lines.size && lines[i].isNotBlank()) {
                    val q = QUOTE.matchEntire(lines[i])
                    body += q?.groupValues?.get(1) ?: lines[i].trim()
                    i++
                }
                blocks += Block.Quote(inline(body.joinToString("\n")))
                continue
            }

            if (ITEM.matches(line)) {
                val items = ArrayList<Triple<Int, String, String>>()
                val indents = ArrayList<Int>()
                while (i < lines.size) {
                    val l = lines[i]
                    val m = ITEM.matchEntire(l)
                    if (m != null) {
                        val indent = m.groupValues[1].replace("\t", "    ").length
                        // Depth by indent: deeper than the last item's opens a level, back to one seen closes to it
                        while (indents.isNotEmpty() && indents.last() > indent) indents.removeAt(indents.lastIndex)
                        if (indents.isEmpty() || indents.last() < indent) indents += indent
                        val depth = (indents.size - 1).coerceAtMost(MAX_DEPTH)
                        val mark = m.groupValues[2]
                        var text = m.groupValues[3]
                        var marker = if (mark[0].isDigit()) mark.dropLast(1) + "." else "•"
                        TASK.matchEntire(text)?.let { t ->
                            marker = if (t.groupValues[1].isBlank()) "☐" else "☑"
                            text = t.groupValues[2]
                        }
                        items += Triple(depth, marker, text)
                        i++
                        continue
                    }
                    if (l.isBlank()) {
                        // A blank line keeps the list going only when another item comes next
                        val next = (i + 1 until lines.size).firstOrNull { lines[it].isNotBlank() }
                        if (next != null && ITEM.matches(lines[next])) { i = next; continue }
                        break
                    }
                    // An indented line carries on the item above; anything else that starts a block ends the list
                    if (items.isNotEmpty() && (l.startsWith(" ") || l.startsWith("\t")) && !startsBlock(l)) {
                        val last = items.removeAt(items.lastIndex)
                        items += last.copy(third = last.third + "\n" + l.trim())
                        i++
                        continue
                    }
                    break
                }
                blocks += Block.ListBlock(items.map { (depth, marker, text) -> Item(depth, marker, inline(text)) })
                continue
            }

            // A paragraph runs to a blank line or the start of another block; its line breaks stay
            val body = ArrayList<String>()
            while (i < lines.size && lines[i].isNotBlank()) {
                if (body.isNotEmpty() && (startsBlock(lines[i]) || isTableStart(lines, i))) break
                body += lines[i].trim().removeSuffix("\\").trimEnd()
                i++
            }
            blocks += Block.Paragraph(inline(body.joinToString("\n")))
        }
        return blocks
    }

    private const val MAX_DEPTH = 3

    /** A row with pipes over a `---|---` row */
    private fun isTableStart(lines: List<String>, i: Int) =
        lines[i].contains('|') && i + 1 < lines.size && DELIMITER.matches(lines[i + 1]) && lines[i + 1].contains('-') &&
            (lines[i + 1].contains('|') || cells(lines[i]).size > 1)

    private fun startsBlock(l: String) = FENCE.matches(l) || HEADING.matches(l) || RULE.matches(l) || QUOTE.matches(l) || ITEM.matches(l)

    /** A table row's cells: outer pipes dropped, `\|` kept as a pipe, pipes inside `code` kept */
    internal fun cells(row: String): List<String> {
        var s = row.trim()
        if (s.startsWith("|")) s = s.substring(1)
        if (s.endsWith("|") && !s.endsWith("\\|")) s = s.dropLast(1)
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var code = false
        var k = 0
        while (k < s.length) {
            val c = s[k]
            when {
                c == '\\' && k + 1 < s.length && s[k + 1] == '|' -> { cur.append('|'); k++ }
                c == '`' -> { code = !code; cur.append(c) }
                c == '|' && !code -> { out += cur.toString().trim(); cur.clear() }
                else -> cur.append(c)
            }
            k++
        }
        out += cur.toString().trim()
        return out
    }

    private const val PUNCTUATION = "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"
    private val BARE_URL = Regex("https?://[^\\s<>()\\[\\]]+[^\\s<>()\\[\\].,;:!?'\"*_~]")

    /** One line's (or paragraph's) inline marks */
    fun inline(source: String): MdText {
        val out = StringBuilder()
        val styles = ArrayList<Style>()
        parseInline(source, 0, source.length, out, styles, depth = 0)
        return MdText(out.toString(), styles.sortedWith(compareBy({ it.start }, { -it.end })))
    }

    private fun parseInline(s: String, from: Int, to: Int, out: StringBuilder, styles: MutableList<Style>, depth: Int) {
        var i = from
        while (i < to) {
            val c = s[i]
            // An escaped mark is the mark itself
            if (c == '\\' && i + 1 < to && s[i + 1] in PUNCTUATION) { out.append(s[i + 1]); i += 2; continue }

            if (c == '`') {
                val run = run(s, i, to, '`')
                val close = findRun(s, i + run, to, '`', run)
                if (close >= 0) {
                    var code = s.substring(i + run, close).replace('\n', ' ')
                    if (code.length >= 2 && code.startsWith(' ') && code.endsWith(' ') && code.isNotBlank()) code = code.substring(1, code.length - 1)
                    val start = out.length
                    out.append(code)
                    styles += Style(start, out.length, Kind.CODE)
                    i = close + run
                    continue
                }
                out.append(s, i, i + run); i += run; continue
            }

            if (depth < 8 && (c == '*' || c == '_' || c == '~')) {
                val run = run(s, i, to, c)
                val width = when {
                    c == '~' -> if (run >= 2) 2 else 0
                    run >= 2 -> 2
                    else -> 1
                }
                val kind = when {
                    c == '~' -> Kind.STRIKE
                    width == 2 -> Kind.BOLD
                    else -> Kind.ITALIC
                }
                if (width > 0 && canOpen(s, i, i + width, to, c)) {
                    // *** opens bold with italic inside
                    val close = findClose(s, i + width, to, c, width)
                    if (close >= 0) {
                        val start = out.length
                        parseInline(s, i + width, close, out, styles, depth + 1)
                        if (out.length > start) styles += Style(start, out.length, kind)
                        i = close + width
                        continue
                    }
                }
                out.append(s, i, i + run); i += run; continue
            }

            if (c == '!' && i + 1 < to && s[i + 1] == '[') {
                val link = link(s, i + 1, to)
                if (link != null) {
                    val start = out.length
                    parseInline(s, i + 2, link.textEnd, out, styles, depth + 1)
                    if (out.length == start) out.append(link.url)
                    // A picture: its alt text with the address, drawn as a link unless the reply's media shows it
                    styles += Style(start, out.length, Kind.IMAGE, link.url)
                    i = link.end
                    continue
                }
            }
            if (c == '[') {
                val link = link(s, i, to)
                if (link != null) {
                    val start = out.length
                    parseInline(s, i + 1, link.textEnd, out, styles, depth + 1)
                    if (out.length == start) out.append(link.url)
                    styles += Style(start, out.length, Kind.LINK, link.url)
                    i = link.end
                    continue
                }
            }
            if (c == '<') {
                val close = s.indexOf('>', i)
                if (close in (i + 1) until to) {
                    val inner = s.substring(i + 1, close)
                    if (Regex("^(https?://|mailto:)\\S+$").matches(inner)) {
                        val start = out.length
                        out.append(inner)
                        styles += Style(start, out.length, Kind.LINK, inner)
                        i = close + 1
                        continue
                    }
                }
            }
            if ((c == 'h' || c == 'H') && (i == 0 || !s[i - 1].isLetterOrDigit())) {
                val m = BARE_URL.matchAt(s, i)
                if (m != null && m.range.last < to) {
                    val start = out.length
                    out.append(m.value)
                    styles += Style(start, out.length, Kind.LINK, m.value)
                    i = m.range.last + 1
                    continue
                }
            }
            out.append(c)
            i++
        }
    }

    private class Link(val textEnd: Int, val url: String, val end: Int)

    /** `[text](url "title")` starting at the `[` at [at]; null when it isn't one */
    private fun link(s: String, at: Int, to: Int): Link? {
        var depth = 0
        var k = at
        var textEnd = -1
        while (k < to) {
            when (s[k]) {
                '\\' -> k++
                '[' -> depth++
                ']' -> { depth--; if (depth == 0) { textEnd = k; break } }
                '`' -> { val r = run(s, k, to, '`'); val c = findRun(s, k + r, to, '`', r); if (c >= 0) k = c + r - 1 }
            }
            k++
        }
        if (textEnd < 0 || textEnd + 1 >= to || s[textEnd + 1] != '(') return null
        var p = textEnd + 2
        var parens = 1
        val urlStart = p
        while (p < to) {
            if (s[p] == '(') parens++
            if (s[p] == ')') { parens--; if (parens == 0) break }
            if (s[p] == '\n') return null
            p++
        }
        if (p >= to) return null
        var url = s.substring(urlStart, p).trim()
        // A title after the address is dropped
        Regex("^(\\S+)\\s+[\"'(].*$").matchEntire(url)?.let { url = it.groupValues[1] }
        url = url.removePrefix("<").removeSuffix(">")
        if (url.isEmpty()) return null
        return Link(textEnd, url, p + 1)
    }

    private fun run(s: String, at: Int, to: Int, c: Char): Int {
        var k = at
        while (k < to && s[k] == c) k++
        return k - at
    }

    /** The next run of exactly [width] [c]s at or after [from] */
    private fun findRun(s: String, from: Int, to: Int, c: Char, width: Int): Int {
        var k = from
        while (k < to) {
            if (s[k] == c) {
                val r = run(s, k, to, c)
                if (r == width) return k
                k += r
            } else k++
        }
        return -1
    }

    /** Opens emphasis: the mark is followed by text, and `_` doesn't sit inside a word (snake_case stays) */
    private fun canOpen(s: String, at: Int, after: Int, to: Int, c: Char): Boolean {
        if (after >= to || s[after].isWhitespace()) return false
        if (c == '_' && at > 0 && s[at - 1].isLetterOrDigit()) return false
        return true
    }

    /** Where the emphasis opened before [from] closes: a run of the same mark after text, not inside code */
    private fun findClose(s: String, from: Int, to: Int, c: Char, width: Int): Int {
        var k = from
        while (k < to) {
            val ch = s[k]
            if (ch == '\\') { k += 2; continue }
            if (ch == '`') {
                val r = run(s, k, to, '`')
                val close = findRun(s, k + r, to, '`', r)
                k = if (close >= 0) close + r else k + r
                continue
            }
            if (ch == c) {
                val r = run(s, k, to, c)
                val before = s[k - 1]
                val afterIdx = k + r
                val wordAfter = c == '_' && afterIdx < to && s[afterIdx].isLetterOrDigit()
                if (!before.isWhitespace() && k > from && !wordAfter) {
                    // A run as wide as the opener closes it; a wider run (***) closes with its first marks
                    if (r == width || r == 3) return k + r - width
                }
                k += r
                continue
            }
            k++
        }
        return -1
    }

    /** [source] without its marks: what a notification or a one-line preview shows */
    fun plain(source: String): String = parse(source).joinToString("\n") { b ->
        when (b) {
            is Block.Paragraph -> b.text.text
            is Block.Heading -> b.text.text
            is Block.Quote -> b.text.text
            is Block.Code -> b.text
            is Block.ListBlock -> b.items.joinToString("\n") { "  ".repeat(it.depth) + it.marker + " " + it.text.text }
            is Block.Table -> (listOf(b.header) + b.rows).joinToString("\n") { r -> r.joinToString(" | ") { it.text } }
            Block.Rule -> ""
        }
    }.replace(Regex("\n{3,}"), "\n\n").trim()

    /** [source] on one line: [plain] with its breaks as spaces */
    fun oneLine(source: String): String = plain(source).replace(Regex("\\s+"), " ").trim()
}
