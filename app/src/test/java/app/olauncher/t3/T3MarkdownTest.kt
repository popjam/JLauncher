package app.olauncher.t3

import app.olauncher.t3.T3Markdown.Block
import app.olauncher.t3.T3Markdown.Kind
import app.olauncher.t3.T3Markdown.Style
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class T3MarkdownTest {

    private fun styles(s: String) = T3Markdown.inline(s).let { t -> t.styles.map { Triple(t.text.substring(it.start, it.end), it.kind, it.url) } }

    @Test fun boldItalicCodeStrike() {
        val t = T3Markdown.inline("a **bold** and *it* or _it2_ with `co*de*` ~~gone~~")
        assertEquals("a bold and it or it2 with co*de* gone", t.text)
        assertEquals(
            listOf(Triple("bold", Kind.BOLD, null), Triple("it", Kind.ITALIC, null), Triple("it2", Kind.ITALIC, null),
                Triple("co*de*", Kind.CODE, null), Triple("gone", Kind.STRIKE, null)),
            styles("a **bold** and *it* or _it2_ with `co*de*` ~~gone~~"),
        )
    }

    @Test fun nestedAndTripleMarks() {
        assertEquals(listOf(Triple("x y", Kind.BOLD, null), Triple("y", Kind.ITALIC, null)), styles("**x *y***"))
        val t = T3Markdown.inline("***both***")
        assertEquals("both", t.text)
        assertEquals(setOf(Kind.BOLD, Kind.ITALIC), t.styles.map { it.kind }.toSet())
    }

    @Test fun marksThatAreNotMarksStay() {
        assertEquals("snake_case_name stays", T3Markdown.inline("snake_case_name stays").text)
        assertTrue(T3Markdown.inline("snake_case_name stays").styles.isEmpty())
        assertEquals("2 * 3 * 4", T3Markdown.inline("2 * 3 * 4").text)
        assertEquals("**not closed", T3Markdown.inline("**not closed").text)
        assertEquals("a `b", T3Markdown.inline("a `b").text)
        assertEquals("*star* [x]", T3Markdown.inline("\\*star\\* \\[x]").text)
    }

    @Test fun links() {
        assertEquals(listOf(Triple("the docs", Kind.LINK, "https://x.io/a_(b)")), styles("see [the docs](https://x.io/a_(b)) now"))
        assertEquals(listOf(Triple("https://x.io/p?q=1", Kind.LINK, "https://x.io/p?q=1")), styles("go to https://x.io/p?q=1."))
        assertEquals(listOf(Triple("https://a.b", Kind.LINK, "https://a.b")), styles("<https://a.b>"))
        assertEquals(listOf(Triple("t", Kind.LINK, "u")), styles("[t](u \"title\")"))
        val bold = styles("[**b**](https://l)")
        assertEquals(setOf(Kind.BOLD, Kind.LINK), bold.map { it.second }.toSet())
        assertEquals("[not a link] (x)", T3Markdown.inline("[not a link] (x)").text)
    }

    @Test fun blocks() {
        val md = """
            # Title
            First line
            second line

            - one
            - two **b**
              - nested
            1. a
            2) b
            - [ ] todo
            - [x] done

            > quoted
            > more

            ```kotlin
            val x = 1 | 2
            ```
            ---
            tail
        """.trimIndent()
        val b = T3Markdown.parse(md)
        assertEquals(Block.Heading(1, T3Markdown.MdText("Title")), b[0])
        assertEquals("First line\nsecond line", (b[1] as Block.Paragraph).text.text)
        val list = b[2] as Block.ListBlock
        assertEquals(listOf("•", "•", "•", "1.", "2.", "☐", "☑"), list.items.map { it.marker })
        assertEquals(listOf(0, 0, 1, 0, 0, 0, 0), list.items.map { it.depth })
        assertEquals("two b", list.items[1].text.text)
        assertEquals("quoted\nmore", (b[3] as Block.Quote).text.text)
        assertEquals(Block.Code("kotlin", "val x = 1 | 2"), b[4])
        assertEquals(Block.Rule, b[5])
        assertEquals("tail", (b[6] as Block.Paragraph).text.text)
        assertEquals(7, b.size)
    }

    @Test fun aListRightAfterAParagraphLine() {
        val b = T3Markdown.parse("Needs you:\n- sign in\n- pay")
        assertEquals("Needs you:", (b[0] as Block.Paragraph).text.text)
        assertEquals(2, (b[1] as Block.ListBlock).items.size)
    }

    @Test fun listItemCarriesOnOverIndentedLines() {
        val list = T3Markdown.parse("- first\n  more of **it**\n- second").single() as Block.ListBlock
        assertEquals("first\nmore of it", list.items[0].text.text)
        assertEquals(listOf(Style(14, 16, Kind.BOLD)), list.items[0].text.styles)
    }

    @Test fun unclosedFenceRunsToTheEnd() {
        assertEquals(listOf(Block.Code(null, "a\n\nb")), T3Markdown.parse("```\na\n\nb"))
    }

    @Test fun tables() {
        val t = T3Markdown.parse("Intro\n| Name | Size | Note |\n|:---|---:|:-:|\n| a | 1 | `x|y` |\n| b \\| c | 2 |\nafter").let {
            assertEquals("Intro", (it[0] as Block.Paragraph).text.text)
            assertEquals("after", (it[2] as Block.Paragraph).text.text)
            it[1] as Block.Table
        }
        assertEquals(listOf("Name", "Size", "Note"), t.header.map { it.text })
        assertEquals(listOf(T3Markdown.Align.LEFT, T3Markdown.Align.RIGHT, T3Markdown.Align.CENTER), t.align)
        assertEquals(listOf("a", "1", "x|y"), t.rows[0].map { it.text })
        // A short row is filled out to the header's width
        assertEquals(listOf("b | c", "2", ""), t.rows[1].map { it.text })
        // Without outer pipes too
        val bare = T3Markdown.parse("a | b\n--|--\n1 | 2").single() as Block.Table
        assertEquals(listOf("1", "2"), bare.rows[0].map { it.text })
    }

    @Test fun plainStripsTheMarks() {
        val md = "## Done\nI moved the **mic** to the `box`. See [PR](https://x).\n\n- one\n- two\n\n| a | b |\n|---|---|\n| 1 | 2 |\n\n```\ncode\n```"
        assertEquals("Done\nI moved the mic to the box. See PR.\n• one\n• two\na | b\n1 | 2\ncode", T3Markdown.plain(md))
        assertEquals("Done I moved", T3Markdown.oneLine("## Done\n\nI   moved"))
    }

    @Test fun crlfAndBlank() {
        assertEquals(emptyList<Block>(), T3Markdown.parse(""))
        assertEquals("a\nb", (T3Markdown.parse("a\r\nb").single() as Block.Paragraph).text.text)
    }
}
