package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NewsletterContentsTest {

    @Test
    fun readsTheJsonThePcWrites() {
        val subs = NewsletterContents.fromJson("""{"version": 1, "profile": "daily", "subreddits": [
            {"name": "worldnews", "stories": [
                {"title": "Big news", "score": 15321, "comments": 840, "path": "OEBPS/post_worldnews_0.xhtml"},
                {"title": "Small news", "path": "OEBPS/post_worldnews_1.xhtml"}]},
            {"name": "r/empty", "stories": []},
            {"name": "science", "stories": [{"title": "", "score": 3, "comments": 0, "path": "OEBPS/post_science_0.xhtml"}, {"title": "no path"}]}
        ]}""")!!
        assertEquals(listOf("worldnews", "science"), subs.map { it.name })
        assertEquals(NewsletterContents.Story("Big news", "OEBPS/post_worldnews_0.xhtml", 15321, 840), subs[0].stories[0])
        assertNull(subs[0].stories[1].score)
        // A story without a title shows its path; one without a path is left out
        assertEquals(listOf("OEBPS/post_science_0.xhtml"), subs[1].stories.map { it.title })
    }

    @Test
    fun notJsonIsNull() {
        assertNull(NewsletterContents.fromJson(null))
        assertNull(NewsletterContents.fromJson("<html>"))
        assertNull(NewsletterContents.fromJson("""{"no": "subreddits"}"""))
    }

    @Test
    fun theBooksContentsWithoutTheJson() {
        val book = Epub.Book("Reddit", listOf(
            Epub.Section("worldnews", listOf(Epub.Page("A", "OEBPS/a.xhtml"), Epub.Page("B", "OEBPS/b.xhtml"))),
            Epub.Section("r/science", listOf(Epub.Page("C", "OEBPS/c.xhtml"))),
        ))
        val subs = NewsletterContents.fromBook(book)
        assertEquals(listOf("worldnews", "science"), subs.map { it.name })
        assertEquals(listOf("A", "B"), subs[0].stories.map { it.title })
        assertNull(subs[0].stories[0].comments)
    }

    @Test
    fun sidecarNames() {
        assertEquals("daily_2026-11-23_21-40.json", NewsletterContents.sidecarName("daily_2026-11-23_21-40.epub"))
    }

    @Test
    fun shortNumbers() {
        assertEquals("999", NewsletterContents.short(999))
        assertEquals("1k", NewsletterContents.short(1000))
        assertEquals("1.2k", NewsletterContents.short(1234))
        assertEquals("15.3k", NewsletterContents.short(15321))
        assertEquals("150k", NewsletterContents.short(150_400))
    }

    @Test
    fun draggingTheIssuesSubredditsMovesThemInTheProfile() {
        val profile = listOf("WorldNews", "AskReddit", "science", "todayilearned", "pics")
        // The issue had worldnews, science and pics (lower case); science was dragged to the top
        assertEquals(listOf("science", "AskReddit", "WorldNews", "todayilearned", "pics"),
            NewsletterContents.reorder(profile, listOf("science", "worldnews", "pics")))
        // pics to the top: the others not in the issue stay where they are
        assertEquals(listOf("pics", "AskReddit", "WorldNews", "todayilearned", "science"),
            NewsletterContents.reorder(profile, listOf("pics", "worldnews", "science")))
        // Nothing moved, and names the profile no longer has
        assertEquals(profile, NewsletterContents.reorder(profile, listOf("worldnews", "gone", "science", "pics")))
        // The whole list (the Subreddits bubble's page)
        assertEquals(profile.reversed(), NewsletterContents.reorder(profile, profile.reversed()))
    }

    @Test
    fun aSubredditTwiceMovesByItsFirst() {
        data class Sub(val name: String, val sort: String)
        val profile = listOf(Sub("all", "hot"), Sub("news", "top"), Sub("all", "controversial"))
        val moved = NewsletterContents.reorder(profile, listOf("news", "all")) { it.name }
        assertEquals(listOf(Sub("news", "top"), Sub("all", "hot"), Sub("all", "controversial")), moved)
    }
}
