package app.olauncher.t3

import app.olauncher.t3.T3ReplyMedia.Part
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3ReplyMediaTest {

    private val shot = T3Media("/home/james/shots/home.png", T3MediaKind.IMAGE, "home.png", "image/png", 48213, 1080, 2400)
    private val cat = T3Media("https://example.com/cat.gif", T3MediaKind.GIF, "cat.gif")
    private val pdf = T3Media("out/report.pdf", T3MediaKind.FILE, "report.pdf", "application/pdf", 90211)
    private val clip = T3Media("out/clip.mp4", T3MediaKind.VIDEO, "clip.mp4")

    @Test
    fun readsTheManifest() {
        val json = JSONArray("""[
            {"source":"/home/james/shots/home.png","kind":"image","name":"home.png","mimeType":"image/png","sizeBytes":48213,"width":1080,"height":2400},
            {"source":"https://example.com/cat.gif","kind":"gif","name":"cat.gif","mimeType":"image/gif"},
            {"source":"out/report.pdf","kind":"file","name":"report.pdf","mimeType":"application/pdf","sizeBytes":90211},
            {"source":"out/report.pdf","kind":"file"},
            {"kind":"image"},
            {"source":"x.weird","kind":"newkind"}
        ]""")
        val media = T3ReplyMedia.parse(json)!!
        assertEquals(listOf(shot, cat.copy(mimeType = "image/gif"), pdf, T3Media("x.weird", T3MediaKind.FILE, "x.weird")), media)
        assertNull(T3ReplyMedia.parse(null))
        // Round trip (the summary page keeps items as JSON)
        assertEquals(media, T3ReplyMedia.parse(JSONArray(T3ReplyMedia.toJson(media).toString())))
    }

    @Test
    fun kindsAndNames() {
        assertEquals(T3MediaKind.GIF, T3ReplyMedia.kindOf("a/b/c.GIF"))
        assertEquals(T3MediaKind.VIDEO, T3ReplyMedia.kindOf("clip.mov"))
        assertEquals(T3MediaKind.IMAGE, T3ReplyMedia.kindOf("https://x.io/p.webp?w=2"))
        assertEquals(T3MediaKind.FILE, T3ReplyMedia.kindOf("Checklist.xlsx"))
        assertEquals("MOT quote.pdf", T3ReplyMedia.nameOf("C:\\Users\\j\\MOT%20quote.pdf"))
        assertEquals("p.webp", T3ReplyMedia.nameOf("https://x.io/p.webp?w=2#top"))
    }

    @Test
    fun withoutAManifestOnlyWebPictures() {
        val md = "![home](/home/james/shots/home.png) and ![](https://example.com/cat.gif)\n\n" +
            "[docs](https://example.com/page) `![](https://x.io/in-code.png)` ![](https://img.io/photo)"
        val media = T3ReplyMedia.fallback(md)
        assertEquals(listOf("https://example.com/cat.gif", "https://img.io/photo"), media.map { it.source })
        assertEquals(listOf(T3MediaKind.GIF, T3MediaKind.IMAGE), media.map { it.kind })
        assertTrue(T3ReplyMedia.fallback(null).isEmpty())
        // A manifest, even an empty one, wins
        assertTrue(T3ReplyMedia.of(emptyList(), md).isEmpty())
    }

    private fun parts(md: String, media: List<T3Media>) = T3ReplyMedia.place(T3Markdown.parse(md), media)

    private fun describe(p: Part): String = when (p) {
        is Part.Media -> "[" + p.media.name + "]"
        is Part.Text -> p.blocks.joinToString(" | ") { b ->
            when (b) {
                is T3Markdown.Block.Paragraph -> b.text.text
                is T3Markdown.Block.ListBlock -> b.items.joinToString(";") { it.text.text }
                is T3Markdown.Block.Heading -> "#" + b.text.text
                else -> b.toString()
            }
        }
    }

    @Test
    fun picturesSitWhereTheTextPutsThem() {
        val placed = parts("## Booked\nTuesday at Kwik Fit.\n\n![front](/home/james/shots/home.png)\n\nBefore you go: bring the logbook. ![](https://example.com/cat.gif) Thanks.", listOf(shot, cat))
        assertEquals(listOf("#Booked | Tuesday at Kwik Fit.", "[home.png]", "Before you go: bring the logbook.", "[cat.gif]", "Thanks."), placed.parts.map(::describe))
        assertTrue(placed.rest.isEmpty())
    }

    @Test
    fun linkedFilesFollowTheirParagraphAndKeepTheText() {
        val placed = parts("Here is [the quote](out/report.pdf) as a PDF.\n\nDone.", listOf(pdf))
        assertEquals(listOf("Here is the quote as a PDF.", "[report.pdf]", "Done."), placed.parts.map(::describe))
    }

    @Test
    fun aParagraphThatIsOnlyLinksBecomesRows() {
        val placed = parts("Files:\n\n- [MOT quote.pdf](out/report.pdf)\n- [clip](out/clip.mp4)\n- a note", listOf(pdf, clip))
        assertEquals(listOf("Files: | a note", "[report.pdf]", "[clip.mp4]"), placed.parts.map(::describe))
        val alone = parts("[report](out/report.pdf).", listOf(pdf))
        assertEquals(listOf("[report.pdf]"), alone.parts.map(::describe))
    }

    @Test
    fun eachOnceAndTheRestAtTheEnd() {
        val placed = parts("![a](out/report.pdf) then ![b](/home/james/shots/home.png) and again ![c](/home/james/shots/home.png)", listOf(shot, pdf, cat))
        // A file written as a picture keeps its alt text (it opens the file) and is a row after the text; a picture shown
        // already isn't shown twice
        assertEquals(listOf("a then", "[home.png]", "and again", "[report.pdf]"), placed.parts.map(::describe))
        assertEquals(listOf(cat), placed.rest)
    }

    @Test
    fun linksToPagesAndUnlistedPathsStayLinks() {
        val placed = parts("See [the site](https://kwik-fit.com/leeds) and [notes](notes.md).", listOf(shot))
        assertEquals(listOf("See the site and notes."), placed.parts.map(::describe))
        assertEquals(listOf(shot), placed.rest)
    }

    @Test
    fun cacheNamesAreStableAndKeepTheExtension() {
        val a = T3ReplyMedia.cacheName("env-pc", "t-1", "turn-1", "/a/b.PNG", T3ReplyMedia.Variant.SMALL)
        assertEquals(a, T3ReplyMedia.cacheName("env-pc", "t-1", "turn-1", "/a/b.PNG", T3ReplyMedia.Variant.SMALL))
        assertTrue(a.endsWith(".png"))
        assertTrue(a != T3ReplyMedia.cacheName("env-pc", "t-1", "turn-1", "/a/b.PNG", T3ReplyMedia.Variant.ORIGINAL))
        assertTrue(a != T3ReplyMedia.cacheName("env-mac", "t-1", "turn-1", "/a/b.PNG", T3ReplyMedia.Variant.SMALL))
        assertTrue(T3ReplyMedia.cacheName(null, "t", null, "noext", T3ReplyMedia.Variant.SMALL).none { it == '.' })
    }

    @Test
    fun prunesOldThenLeastRecentlyUsed() {
        val day = 86_400_000L
        val now = 100 * day
        val files = listOf(
            T3ReplyMedia.Cached("old", 10, now - 31 * day),
            T3ReplyMedia.Cached("a", 100, now - 5 * day),
            T3ReplyMedia.Cached("b", 100, now - 1 * day),
            T3ReplyMedia.Cached("c", 100, now),
        )
        assertEquals(listOf("old"), T3ReplyMedia.toPrune(files, now, 30 * day, 1000))
        assertEquals(listOf("old", "a", "b"), T3ReplyMedia.toPrune(files, now, 30 * day, 150))
    }

    @Test
    fun sizes() {
        assertEquals("84 KB", T3ReplyMedia.size(86_016))
        assertEquals("12 KB", T3ReplyMedia.size(12_000))
        assertEquals("1.5 MB", T3ReplyMedia.size(1_572_864))
        assertEquals("900 B", T3ReplyMedia.size(900))
    }

    @Test
    fun earlierPicturesKeepOnlyPictures() {
        val json = org.json.JSONObject("""{"turnId":"run-1","media":[
            {"source":"/home/james/shots/home.png","kind":"image","name":"home.png","mimeType":"image/png","sizeBytes":48213,"width":1080,"height":2400},
            {"source":"out/report.pdf","kind":"file","name":"report.pdf"}
        ]}""")
        val pictures = T3ReplyMedia.pictures(json)
        assertEquals(T3ReplyPictures("run-1", listOf(shot)), pictures)
        assertEquals(pictures, T3ReplyMedia.pictures(T3ReplyMedia.toJson(pictures!!)))
        assertNull(T3ReplyMedia.pictures(null))
        assertNull(T3ReplyMedia.pictures(org.json.JSONObject("""{"media":[{"source":"a.png","kind":"image"}]}""")))
        assertNull(T3ReplyMedia.pictures(org.json.JSONObject("""{"turnId":"run-1","media":[{"source":"a.pdf","kind":"file"}]}""")))
    }

    @Test
    fun rowPicturesShareOneHeightAndStayInTheRoom() {
        val phone = T3ReplyMedia.Box(1080, 2400)
        val wide = T3ReplyMedia.Box(2400, 600)
        assertEquals(T3ReplyMedia.Box(115, 256), T3ReplyMedia.rowBox(256, 420, 1, phone, 1.5f))
        assertEquals(T3ReplyMedia.Box(420, 105), T3ReplyMedia.rowBox(256, 420, 1, wide, 1.5f))
        assertEquals(T3ReplyMedia.Box(327, 81), T3ReplyMedia.rowBox(256, 420, 3, wide, 1.5f))
        assertEquals(T3ReplyMedia.Box(60, 60), T3ReplyMedia.rowBox(256, 420, 1, T3ReplyMedia.Box(40, 40), 1.5f))
        assertEquals(T3ReplyMedia.Box(192, 256), T3ReplyMedia.rowBox(256, 420, 1, null, 1.5f))
    }

    @Test
    fun aKeptItemStillHasItsEarlierPictures() {
        val item = T3Models.item(org.json.JSONObject("""{"id":"a","kind":"done","threadId":"t","turnId":"run-2",
            "earlier":{"turnId":"run-1","media":[{"source":"a.png","kind":"image","name":"a.png"}]}}"""))!!
        assertEquals("run-1", item.earlier!!.turnId)
        assertEquals(item.earlier, T3Models.item(T3ItemJson.of(item))!!.earlier)
    }
}
